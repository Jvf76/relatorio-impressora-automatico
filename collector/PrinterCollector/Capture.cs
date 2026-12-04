using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using System.Text.Json;
using System.Net;
using System.Reflection;
namespace PrinterCollector;

sealed class Capture : IDisposable
{
    readonly WebView2 view; readonly Uri origin; readonly HashSet<string> visited = []; readonly CapturePolicy policy; readonly Guid attemptId=Guid.NewGuid(); string? renderDirectory;
    public Capture(WebView2 view, string printer)
    {
        this.view = view;
        origin = new Uri(printer.Contains("://") ? printer : "http://" + printer);
        if ((origin.Scheme != "http" && origin.Scheme != "https") || !IPAddress.TryParse(origin.Host, out var ip) || ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork)
            throw new InvalidOperationException("Informe o IP IPv4 local da impressora.");
        policy = new CapturePolicy(origin);
        var b = ip.GetAddressBytes();
        if (!(b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168)) || !string.IsNullOrEmpty(origin.UserInfo))
            throw new InvalidOperationException("Somente IP privado da impressora configurada é permitido.");
    }
    void Log(string code) => State.Log($"{code} attempt={attemptId}");
    bool Allowed(string s) => policy.Allowed(s);
    public async Task Initialize()
    {
        Log("WEBVIEW_INITIALIZING");
        var env = await CoreWebView2Environment.CreateAsync(Directory.Exists(Path.Combine(AppContext.BaseDirectory, "WebView2")) ? Path.Combine(AppContext.BaseDirectory, "WebView2") : null, Path.Combine(State.Root, "browser"));
        await view.EnsureCoreWebView2Async(env);
        var core = view.CoreWebView2;
        core.Settings.AreDevToolsEnabled = false;
        core.Settings.AreDefaultContextMenusEnabled = false;
        core.Settings.IsPasswordAutosaveEnabled = false;
        core.Settings.IsGeneralAutofillEnabled = false;
        core.NewWindowRequested += (_, e) => e.Handled = true;
        core.DownloadStarting += (_, e) => e.Cancel = true;
        core.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
        core.NavigationStarting += Navigation;
        core.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All);
        core.WebResourceRequested += Resource;
    }
    void Navigation(object? sender, CoreWebView2NavigationStartingEventArgs e)
    {
        if (!Allowed(e.Uri)){e.Cancel=true;Log(policy.IsRendering?"PDF_NAVIGATION_BLOCKED":"PRINTER_NAVIGATION_BLOCKED");}
    }
    void Resource(object? sender, CoreWebView2WebResourceRequestedEventArgs e)
    {
        if (!policy.ResourceAllowed(e.Request.Method,e.Request.Uri)){
            if(policy.IsRendering)Log("PDF_RESOURCE_BLOCKED");
            e.Response=view.CoreWebView2.Environment.CreateWebResourceResponse(new MemoryStream(),403,"Blocked","");
        }
    }
    async Task Navigate(string url)
    {
        var done=new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var attempt=new NavigationAttempt(url);
        EventHandler<CoreWebView2NavigationStartingEventArgs> start=(_,e)=>attempt.Start(e.Uri,e.NavigationId);
        EventHandler<CoreWebView2NavigationCompletedEventArgs> complete=(_,e)=>{
            if(!attempt.Matches(e.NavigationId))return;
            if(e.IsSuccess)done.TrySetResult();
            else{
                Log($"{(policy.IsRendering?"PDF":"PRINTER")}_NAVIGATION_FAILED status={e.WebErrorStatus} http={e.HttpStatusCode}");
                done.TrySetException(new CaptureFailure(policy.IsRendering?"PDF_RENDER_FAILED":"PRINTER_LOAD_FAILED",
                    policy.IsRendering?"O contador foi lido, mas o documento local do PDF não abriu. Consulte o log da coleta.":"Não foi possível abrir a página da impressora. Confira IP e rede."));
            }
        };
        view.CoreWebView2.NavigationStarting+=start;view.CoreWebView2.NavigationCompleted+=complete;
        try{view.CoreWebView2.Navigate(url);await done.Task.WaitAsync(TimeSpan.FromSeconds(policy.IsRendering?10:15));}
        catch(TimeoutException){Log(policy.IsRendering?"PDF_NAVIGATION_TIMEOUT":"PRINTER_NAVIGATION_TIMEOUT");throw new CaptureFailure("NAVIGATION_TIMEOUT","A página não terminou de carregar dentro do prazo. Consulte o log da coleta.");}
        finally{view.CoreWebView2.NavigationStarting-=start;view.CoreWebView2.NavigationCompleted-=complete;}
    }
    public async Task<(Reading reading, string path)> Run(Settings settings)
    {
        string script;
        using (var reader = new StreamReader(Assembly.GetExecutingAssembly().GetManifestResourceStream("PrinterCollector.extract.js")!))
            script = reader.ReadToEnd();
        var pending = new Queue<string>();
        pending.Enqueue(origin.AbsoluteUri);
        JsonElement? result = null;
        for (int page = 0; page < 8 && pending.Count > 0 && result == null; page++)
        {
            var url = pending.Dequeue();
            if (!Allowed(url) || !visited.Add(url))
                continue;
            Log("PRINTER_PAGE_LOADING");
            await Navigate(url);
            for (int retry = 0; retry < 5; retry++)
            {
                var json = await view.CoreWebView2.ExecuteScriptAsync(script + ";(()=>{const docs=[];function visit(w){try{docs.push(w.document);for(let i=0;i<w.frames.length;i++)visit(w.frames[i]);}catch{}}visit(window);let result=null;const links=[];for(const d of docs){try{result=PrinterExtract.parse(d.body.innerText);}catch{}for(const a of d.querySelectorAll('a[href]'))if(/estat.*dispositivo|device.*stat|relat[oó]rios|reports/i.test(a.textContent))links.push(a.href);}return {result,links};})()");
                var j = JsonSerializer.Deserialize<JsonElement>(json);
                if (j.GetProperty("result").ValueKind == JsonValueKind.Object)
                {
                    result = j.GetProperty("result").Clone();
                    break;
                }
                foreach (var link in j.GetProperty("links").EnumerateArray())
                {
                    var next = link.GetString();
                    if (next != null && Allowed(next) && !visited.Contains(next) && pending.Count < 16)
                        pending.Enqueue(next);
                }
                await Task.Delay(500);
            }
        }
        if (result == null)
            throw new InvalidOperationException("A página de estatísticas não foi localizada neste firmware. Nenhum relatório foi gerado. A TI precisa validar o caminho da página.");
        Log("APPROVED_COUNTER_FOUND");
        var v = result.Value;
        string serial = v.GetProperty("serial").GetString()!, model = v.GetProperty("model").GetString()!;
        if (serial != settings.Serial || model != settings.Model)
            throw new CaptureFailure("PRINTER_IDENTITY_MISMATCH","Modelo ou série diferente do cadastro. Confira a impressora com a TI.");
        Log("PRINTER_IDENTITY_CONFIRMED");
        DateTimeOffset at = DateTimeOffset.FromUnixTimeMilliseconds(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        string html=ReportDocument.Build(settings.Store,model,serial,v.GetProperty("section").GetString()!,at);
        // A generated file in a dedicated local mapping avoids NavigateToString's opaque URI.
        // There is no DNS request or new server; access remains restricted to this one document.
        renderDirectory=Path.Combine(State.Root,"render",attemptId.ToString("N"));
        Directory.CreateDirectory(renderDirectory);
        string renderUrl=policy.BeginRender(attemptId);
        await File.WriteAllTextAsync(Path.Combine(renderDirectory,attemptId.ToString("N")+".html"),html,System.Text.Encoding.UTF8);
        view.CoreWebView2.SetVirtualHostNameToFolderMapping(CapturePolicy.LocalHost,renderDirectory,CoreWebView2HostResourceAccessKind.Deny);
        Log("PDF_LOCAL_DOCUMENT_LOADING");
        await Navigate(renderUrl);
        Log("PDF_LOCAL_DOCUMENT_READY");
        var height = await view.CoreWebView2.ExecuteScriptAsync("document.body.scrollHeight");
        if (!int.TryParse(height, out var pixels) || pixels > 1000)
            throw new CaptureFailure("PDF_LAYOUT_TOO_LONG","O contador foi lido, mas o conteúdo excede uma página. A TI precisa revisar o relatório.");
        Log("PDF_LAYOUT_VALIDATED");
        var dir = Path.Combine(State.Root, "reports");
        Directory.CreateDirectory(dir);
        Guid id = Guid.NewGuid();
        string path = Path.Combine(dir, id + ".pdf");
        string pendingPath = Path.Combine(dir, id + ".partial.pdf");
        var print = view.CoreWebView2.Environment.CreatePrintSettings();
        print.ShouldPrintBackgrounds = false;print.ShouldPrintHeaderAndFooter = false;
        print.PageWidth=210/25.4;print.PageHeight=297/25.4;
        print.MarginTop=print.MarginBottom=print.MarginLeft=print.MarginRight=10/25.4;
        try{
            Log("PDF_PRINT_STARTED");
            if(!await view.CoreWebView2.PrintToPdfAsync(pendingPath,print))throw new CaptureFailure("PDF_PRINT_FAILED","O documento abriu, mas o Windows não conseguiu salvar o PDF.");
            byte[] pdf=await File.ReadAllBytesAsync(pendingPath);
            if(pdf.Length<5||pdf.Length>3*1024*1024||System.Text.Encoding.ASCII.GetString(pdf,0,5)!="%PDF-")throw new CaptureFailure("PDF_FILE_INVALID","O PDF gerado não passou na validação de arquivo.");
            File.Move(pendingPath,path);
            Log("PDF_CREATED");
            foreach(var old in Directory.GetFiles(dir,"*.pdf").OrderByDescending(File.GetCreationTimeUtc).Skip(10))
                try{File.Delete(old);}catch{Log("PDF_RETENTION_CLEANUP_PENDING");}
            return(new Reading(id,at,serial,model,v.GetProperty("counter").GetInt64(),v.GetProperty("field").GetString()!,Convert.ToBase64String(pdf)),path);
        }finally{if(File.Exists(pendingPath))try{File.Delete(pendingPath);}catch{Log("PDF_PARTIAL_CLEANUP_PENDING");}}
    }
    public void Dispose()
    {
        if (view.CoreWebView2 != null)
        {
            view.CoreWebView2.NavigationStarting -= Navigation;
            view.CoreWebView2.WebResourceRequested -= Resource;
            if(renderDirectory!=null)try{view.CoreWebView2.ClearVirtualHostNameToFolderMapping(CapturePolicy.LocalHost);}catch{Log("PDF_MAPPING_CLEANUP_PENDING");}
        }
        if(renderDirectory!=null)try{Directory.Delete(renderDirectory,true);}catch{Log("PDF_TEMP_CLEANUP_PENDING");}
    }
}
