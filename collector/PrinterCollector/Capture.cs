using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using System.Text.Json;
using System.Net;
using System.Reflection;
namespace PrinterCollector;

sealed class Capture : IDisposable
{
    readonly WebView2 view; readonly Uri origin; readonly HashSet<string> visited = []; bool rendering;
    public Capture(WebView2 view, string printer)
    {
        this.view = view;
        origin = new Uri(printer.Contains("://") ? printer : "http://" + printer);
        if ((origin.Scheme != "http" && origin.Scheme != "https") || !IPAddress.TryParse(origin.Host, out var ip) || ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork)
            throw new InvalidOperationException("Informe o IP IPv4 local da impressora.");
        var b = ip.GetAddressBytes();
        if (!(b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168)) || !string.IsNullOrEmpty(origin.UserInfo))
            throw new InvalidOperationException("Somente IP privado da impressora configurada é permitido.");
    }
    bool Allowed(string s) => Uri.TryCreate(s, UriKind.Absolute, out var u) && u.Scheme == origin.Scheme && u.Host == origin.Host && u.Port == origin.Port;
    public async Task Initialize()
    {
        State.Log("WEBVIEW_INITIALIZING");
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
        if (!Allowed(e.Uri) && !(rendering && e.Uri == "about:blank"))
            e.Cancel = true;
    }
    void Resource(object? sender, CoreWebView2WebResourceRequestedEventArgs e)
    {
        if (e.Request.Method != "GET" || !Allowed(e.Request.Uri))
            e.Response = view.CoreWebView2.Environment.CreateWebResourceResponse(new MemoryStream(), 403, "Blocked", "");
    }
    async Task Navigate(string url)
    {
        var done = new TaskCompletionSource();
        EventHandler<CoreWebView2NavigationCompletedEventArgs>? h = null;
        h = (_, e) => { if (e.IsSuccess) done.TrySetResult(); else done.TrySetException(new InvalidOperationException("Falha ao abrir página. Confira conexão e certificado da impressora.")); };
        view.CoreWebView2.NavigationCompleted += h;
        try
        {
            view.CoreWebView2.Navigate(url);
            await done.Task.WaitAsync(TimeSpan.FromSeconds(15));
        }
        finally { view.CoreWebView2.NavigationCompleted -= h; }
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
            State.Log("PRINTER_PAGE_LOADING");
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
        State.Log("APPROVED_COUNTER_FOUND");
        var v = result.Value;
        string serial = v.GetProperty("serial").GetString()!, model = v.GetProperty("model").GetString()!;
        if (serial != settings.Serial || model != settings.Model)
            throw new InvalidOperationException("Modelo ou série diferente do cadastro. Confira a impressora com a TI.");
        DateTimeOffset at = DateTimeOffset.FromUnixTimeMilliseconds(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        string html = "<!doctype html><html lang='pt-BR'><meta charset='utf-8'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none';style-src 'unsafe-inline'\"><style>body{font:13px Arial;margin:25px}pre{font:12px Arial;white-space:pre-wrap}h1{font-size:20px}</style><h1>Estatísticas do dispositivo</h1><p>" + WebUtility.HtmlEncode(settings.Store + " · " + model + " · Série " + serial) + "</p><p>Coleta: " + at.ToLocalTime().ToString("dd/MM/yyyy HH:mm:ss zzz") + "</p><pre>" + WebUtility.HtmlEncode(v.GetProperty("section").GetString()) + "</pre><p>Seção extraída da página web da impressora. PDF preparado pelo coletor; não é o Relatório de ativo do firmware.</p></html>";
        rendering = true;
        var loaded = new TaskCompletionSource();
        EventHandler<CoreWebView2NavigationCompletedEventArgs>? handler = (_, e) => { if (e.IsSuccess) loaded.TrySetResult(); else loaded.TrySetException(new Exception("PDF_RENDER_FAILED")); };
        view.CoreWebView2.NavigationCompleted += handler;
        try
        {
            view.CoreWebView2.NavigateToString(html);
            await loaded.Task.WaitAsync(TimeSpan.FromSeconds(10));
        }
        finally { view.CoreWebView2.NavigationCompleted -= handler; }
        var height = await view.CoreWebView2.ExecuteScriptAsync("document.body.scrollHeight");
        if (!int.TryParse(height, out var pixels) || pixels > 950)
            throw new InvalidOperationException("Conteúdo excede uma página. A TI precisa revisar o modelo de relatório.");
        var dir = Path.Combine(State.Root, "reports");
        Directory.CreateDirectory(dir);
        foreach (var old in Directory.GetFiles(dir, "*.pdf").OrderByDescending(File.GetCreationTimeUtc).Skip(9))
            File.Delete(old);
        Guid id = Guid.NewGuid();
        string path = Path.Combine(dir, id + ".pdf");
        var print = view.CoreWebView2.Environment.CreatePrintSettings();
        print.ShouldPrintBackgrounds = false;
        print.ShouldPrintHeaderAndFooter = false;
        if (!await view.CoreWebView2.PrintToPdfAsync(path, print))
            throw new InvalidOperationException("Não foi possível criar o PDF.");
        State.Log("PDF_CREATED");
        byte[] pdf = await File.ReadAllBytesAsync(path);
        if (pdf.Length > 3 * 1024 * 1024)
            throw new InvalidOperationException("PDF excede o limite permitido.");
        return (new Reading(id, at, serial, model, v.GetProperty("counter").GetInt64(), v.GetProperty("field").GetString()!, Convert.ToBase64String(pdf)), path);
    }
    public void Dispose()
    {
        if (view.CoreWebView2 != null)
        {
            view.CoreWebView2.NavigationStarting -= Navigation;
            view.CoreWebView2.WebResourceRequested -= Resource;
        }
    }
}
