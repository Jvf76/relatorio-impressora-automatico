using System.Security.Cryptography;
using System.Text.Json;
using System.Net.Http.Headers;
using System.Net.Http.Json;
namespace PrinterCollector;

record Settings(string Server, string Printer, string Store, Guid InstallationId, string Secret, string? Token = null, Guid? CollectorId = null, string Serial = "", string Model = "", string UpdatePublisher = "");
record Reading(Guid Id, DateTimeOffset CollectedAt, string Serial, string Model, long Counter, string Field, string PdfBase64);
static class State
{
    public static string Version => System.Reflection.Assembly.GetExecutingAssembly().GetName().Version!.ToString(3);
    public static readonly string Root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "UaiRelatorios");
    public static string SettingsPath => Path.Combine(Root, "settings.bin");
    public static void Save<T>(string path, T value)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        byte[] bytes = ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(value), null, DataProtectionScope.CurrentUser);
        File.WriteAllBytes(path + ".new", bytes);
        File.Move(path + ".new", path, true);
    }
    public static T Load<T>(string path) => JsonSerializer.Deserialize<T>(ProtectedData.Unprotect(File.ReadAllBytes(path), null, DataProtectionScope.CurrentUser))!;
    public static void Log(string code)
    {
        Directory.CreateDirectory(Root);
        string p = Path.Combine(Root, "events.log");
        if (File.Exists(p) && new FileInfo(p).Length > 1048576)
            File.Move(p, p + ".old", true);
        File.AppendAllText(p, $"{DateTimeOffset.UtcNow:O} {code}\n");
    }
    public static string NewSecret() => Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
    public static HttpClient Client(Settings s, bool authenticated = true)
    {
        if (!Uri.TryCreate(s.Server, UriKind.Absolute, out var u) || u.Scheme != "https" || !string.IsNullOrEmpty(u.UserInfo))
            throw new InvalidOperationException("O servidor precisa utilizar HTTPS válido.");
        var c = new HttpClient(new HttpClientHandler { AllowAutoRedirect = false }) { BaseAddress = u, Timeout = TimeSpan.FromSeconds(25), MaxResponseContentBufferSize = 4500000 };
        if (authenticated)
            c.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", $"{s.CollectorId}:{s.Secret}");
        return c;
    }
    public static async Task<JsonElement> Post(Settings s, string endpoint, object payload, bool authenticated = true)
    {
        using var c = Client(s, authenticated);
        using var r = await c.PostAsJsonAsync(endpoint, payload);
        if (r.StatusCode == System.Net.HttpStatusCode.Unauthorized)
            throw new UnauthorizedAccessException("Credencial revogada ou inválida. Procure a TI.");
        if (!r.IsSuccessStatusCode)
        {
            string code = "REQUEST_FAILED";
            try
            {
                var j = await r.Content.ReadFromJsonAsync<JsonElement>();
                code = j.GetProperty("code").GetString() ?? code;
            }
            catch { }
            throw new InvalidOperationException("Servidor: " + code);
        }
        return await r.Content.ReadFromJsonAsync<JsonElement>();
    }
    public static string[] Queue() => Directory.Exists(Path.Combine(Root, "queue")) ? Directory.GetFiles(Path.Combine(Root, "queue"), "*.bin").OrderBy(File.GetCreationTimeUtc).ToArray() : [];
    public static void Enqueue(Reading r)
    {
        foreach (var f in Queue())
            if (File.GetCreationTimeUtc(f) < DateTime.UtcNow.AddDays(-7))
            {
                File.Delete(f);
                Log("QUEUE_EXPIRED");
            }
        if (Queue().Length >= 100 || Queue().Sum(f => new FileInfo(f).Length) + System.Text.Json.JsonSerializer.SerializeToUtf8Bytes(r).Length + 1024 > 100 * 1024 * 1024)
            throw new InvalidOperationException("Fila local cheia. Reconecte ao servidor antes de coletar novamente.");
        Save(Path.Combine(Root, "queue", r.Id + ".bin"), r);
    }
    public static async Task Flush(Settings s)
    {
        foreach (var f in Queue())
        {
            var r = Load<Reading>(f);
            if (r.CollectedAt < DateTimeOffset.UtcNow.AddDays(-7))
            {
                File.Delete(f);
                Log("QUEUE_EXPIRED");
                continue;
            }
            await Post(s, "api/collector/reports", r);
            File.Delete(f);
            Log("REPORT_UPLOADED");
        }
    }
}
