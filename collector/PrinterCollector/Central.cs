using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text.Json;
namespace PrinterCollector;

record CentralConfig(string Printer, Guid InstallationId, string Secret, string? Token = null, Guid? CollectorId = null);
record CentralPending(Guid TaskId, DateTimeOffset Deadline, Reading? Report, string? Error);
sealed class Central : IDisposable
{
    public const string Server = "https://relatorioimpressoras.uaitelecom.com.br";
    public static readonly string ConfigPath = Path.Combine(State.Root, "central.bin");
    static readonly string PendingPath = Path.Combine(State.Root, "central-pending.bin");
    readonly HttpClient http;
    public Central(HttpMessageHandler? transport = null)
    {
        http = new HttpClient(transport ?? new HttpClientHandler { AllowAutoRedirect = false }) { BaseAddress = new Uri(Server + "/api/"), Timeout = TimeSpan.FromSeconds(25) };
    }
    public static bool Configured => File.Exists(ConfigPath);
    public static void Prepare(string printer, string token)
    {
        if (Configured)
            throw new CaptureFailure("ENROLLMENT_EXISTS", "Este computador já possui vínculo ou ativação pendente. Use Verificar conexão.");
        var secret = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
        State.Save(ConfigPath, new CentralConfig(printer, Guid.NewGuid(), secret, token));
    }
    async Task<JsonElement> Post(string path, object body, string? auth = null)
    {
        using var message = new HttpRequestMessage(HttpMethod.Post, path) { Content = JsonContent.Create(body) };
        if (auth != null)
            message.Headers.Authorization = new AuthenticationHeaderValue("Bearer", auth);
        using var response = await http.SendAsync(message);
        if (!response.IsSuccessStatusCode)
        {
            string code = "SERVER_REQUEST_FAILED";
            try
            {
                var j = await response.Content.ReadFromJsonAsync<JsonElement>();
                var c = j.GetProperty("code").GetString();
                if (c != null && System.Text.RegularExpressions.Regex.IsMatch(c, "^[A-Z_]{3,60}$"))
                    code = c;
            }
            catch { }
            throw new CaptureFailure(code, code switch
            {
                "ACTIVATION_INVALID" => "Código não reconhecido. Confira se foi copiado por completo.",
                "ACTIVATION_EXPIRED" => "Este código expirou. Solicite um novo à TI.",
                "ACTIVATION_USED" => "Este código já foi utilizado em outra instalação. Solicite outro à TI.",
                "ACTIVATION_REVOKED" => "Esta autorização foi cancelada. Solicite um novo código à TI.",
                "RATE_LIMIT" => "Muitas tentativas. Aguarde alguns minutos antes de tentar novamente.",
                "DEVICE_UNAUTHORIZED" => "O vínculo não foi autorizado pelo servidor. Consulte a TI; não apague os dados locais.",
                "TASK_EXPIRED" => "O prazo desta coleta terminou. Solicite uma nova coleta pelo painel.",
                _ => "Não foi possível concluir a comunicação com o servidor. Os dados do vínculo foram preservados."
            });
        }
        return await response.Content.ReadFromJsonAsync<JsonElement>();
    }
    public static bool NeedsEnrollment => Configured && State.Load<CentralConfig>(ConfigPath).CollectorId == null;
    public static void ReplacePendingToken(string printer, string token)
    {
        var c = State.Load<CentralConfig>(ConfigPath);
        if (c.CollectorId != null)
            throw new CaptureFailure("ALREADY_ACTIVATED", "Este computador já está ativado. Não precisa de outro código; use Verificar conexão.");
        State.Save(ConfigPath, c with
        {
            Printer = printer,
            Token = token
        });
    }
    public static string PrinterAddress => State.Load<CentralConfig>(ConfigPath).Printer;
    public static void ChangePrinter(string printer)
    {
        if (!System.Net.IPAddress.TryParse(printer, out var ip) || ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork)
            throw new CaptureFailure("PRINTER_IP_INVALID", "Informe somente o IP local da impressora, por exemplo 192.168.30.200.");
        var b=ip.GetAddressBytes();
        if (!(b[0]==10 || (b[0]==172 && b[1]>=16 && b[1]<=31) || (b[0]==192 && b[1]==168)))
            throw new CaptureFailure("PRINTER_IP_INVALID", "Informe o IP da impressora na rede local.");
        var c=State.Load<CentralConfig>(ConfigPath);
        State.Save(ConfigPath,c with {Printer=ip.ToString()});
        State.Log("PRINTER_ADDRESS_CHANGED");
    }
    string stage = "IDLE";
    public async Task Tick(Func<Settings, Task<Reading>> capture, Action<string> status)
    {
        try { await RunTick(capture, status); }
        catch (Exception e) { State.Log($"CENTRAL_STEP_FAILED stage={stage} type={e.GetType().Name} code=0x{e.HResult:X8}"); throw; }
    }
    async Task RunTick(Func<Settings, Task<Reading>> capture, Action<string> status)
    {
        stage = "LOAD_CONFIGURATION";
        var c = State.Load<CentralConfig>(ConfigPath);
        if (c.CollectorId == null)
        {
            status("Vinculando esta loja ao servidor…");
            stage = "ACTIVATE";
            var enrollment = await Post("collector/activate", new
            {
                token = c.Token,
                installationId = c.InstallationId,
                secret = c.Secret
            });
            c = c with
            {
                CollectorId = enrollment.GetProperty("id").GetGuid(),
                Token = null
            };
            State.Save(ConfigPath, c);
            State.Log("CENTRAL_ACTIVATED");
        }
        var auth = c.CollectorId + ":" + c.Secret;
        stage = "HEARTBEAT";
        var heartbeat = await Post("collector/heartbeat", new
        {
            version = State.Version
        }, auth);
        stage = "HEARTBEAT_RESPONSE";
        State.Log("CENTRAL_HEARTBEAT_OK");
        string store = heartbeat.GetProperty("store").GetString()!, model = heartbeat.GetProperty("model").GetString()!, serial = heartbeat.GetProperty("serial").GetString()!;
        if (File.Exists(PendingPath))
        {
            stage = "LOAD_PENDING_RESULT";
            var pending = State.Load<CentralPending>(PendingPath);
            if (pending.Deadline <= DateTimeOffset.UtcNow)
            {
                File.Delete(PendingPath);
                State.Log("CENTRAL_RESULT_EXPIRED");
            }
            else
            {
                await Submit(pending, auth);
                status(store + " — coleta recebida pelo servidor.");
                return;
            }
        }
        stage = "CLAIM_TASK";
        var task = await Post("collector/tasks/claim", new
        {
        }, auth);
        stage = "CLAIM_RESPONSE";
        if (!task.TryGetProperty("id", out var id))
        {
            status(store + " — online, aguardando coleta pelo painel.");
            return;
        }
        stage = "TASK_DEADLINE";
        var deadline = task.GetProperty("deadline").GetDateTimeOffset();
        Reading? reading = null;
        string? error = null;
        status(store + " — coletando para o painel…");
        try
        {
            if (model != "Lexmark MX511de" || model != task.GetProperty("model").GetString() || serial != task.GetProperty("serial").GetString())
                throw new InvalidOperationException();
            reading = await capture(new Settings(c.Printer, store, serial, model));
        }
        catch (Exception) { error = "CAPTURE_FAILED"; State.Log("CENTRAL_CAPTURE_FAILED"); }
        var result = new CentralPending(id.GetGuid(), deadline, reading, error);
        State.Save(PendingPath, result);
        await Submit(result, auth);
        status(error == null ? store + " — coleta enviada ao painel." : store + " — falha informada ao painel; confira a impressora.");
    }
    async Task Submit(CentralPending p, string auth)
    {
        stage = "SUBMIT_RESULT";
        await Post("collector/tasks/" + p.TaskId + "/result", new
        {
            report = p.Report,
            error = p.Error
        }, auth);
        File.Delete(PendingPath);
        State.Log("CENTRAL_RESULT_ACCEPTED");
    }
    public async Task Unregister()
    {
        var c = State.Load<CentralConfig>(ConfigPath);
        if (c.CollectorId != null)
            await Post("collector/unregister", new
            {
            }, c.CollectorId + ":" + c.Secret);
    }
    public void Dispose() => http.Dispose();
}
