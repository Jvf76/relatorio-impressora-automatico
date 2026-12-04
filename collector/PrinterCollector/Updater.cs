using System.Reflection;
using System.Diagnostics;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
namespace PrinterCollector;

static class Updater
{
    // Pin configured at release build, never taken from the remote manifest.
    static string PublisherSha256 => System.Reflection.Assembly.GetExecutingAssembly().GetCustomAttributes<System.Reflection.AssemblyMetadataAttribute>().FirstOrDefault(a => a.Key == "UpdatePublisher")?.Value ?? "";
    public static async Task Run(Settings settings, Action exitForUpdate)
    {
        if (PublisherSha256.Length != 64)
        {
            MessageBox.Show("Atualizações ainda não foram habilitadas pela TI. É necessário assinar os pacotes e configurar o certificado do editor na distribuição inicial.", "Atualização segura");
            return;
        }
        using var api = State.Client(settings);
        using var response = await api.GetAsync("api/collector/release");
        response.EnsureSuccessStatusCode();
        var manifest = await response.Content.ReadFromJsonAsync<JsonElement>();
        if (!manifest.TryGetProperty("version", out var v) || !Version.TryParse(v.GetString(), out var version) || !UpdatePolicy.Newer(version.ToString(), State.Version))
        {
            MessageBox.Show("Nenhuma versão mais recente publicada.");
            return;
        }
        var uri = new Uri(manifest.GetProperty("url").GetString()!);
        long size = manifest.GetProperty("size").GetInt64();
        string hash = manifest.GetProperty("sha256").GetString()!;
        if (!UpdatePolicy.Package(uri.AbsoluteUri, size, hash))
            throw new InvalidOperationException("Manifesto de atualização inválido.");
        if (MessageBox.Show("Baixar e instalar a versão " + version + "? O cadastro será preservado.", "Atualização", MessageBoxButtons.YesNo) != DialogResult.Yes)
            return;
        string dir = Path.Combine(State.Root, "updates");
        Directory.CreateDirectory(dir);
        string path = Path.Combine(dir, Guid.NewGuid() + ".exe");
        try
        {
            using var download = new HttpClient(new HttpClientHandler { AllowAutoRedirect = false }) { Timeout = TimeSpan.FromMinutes(10) };
            using var remote = await download.GetAsync(uri, HttpCompletionOption.ResponseHeadersRead);
            remote.EnsureSuccessStatusCode();
            using (var output = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                using var input = await remote.Content.ReadAsStreamAsync();
                byte[] buffer = new byte[65536];
                long total = 0;
                int read;
                while ((read = await input.ReadAsync(buffer)) > 0)
                {
                    total += read;
                    if (total > size)
                        throw new InvalidOperationException("Tamanho de atualização inválido.");
                    await output.WriteAsync(buffer.AsMemory(0, read));
                }
                if (total != size)
                    throw new InvalidOperationException("Download incompleto.");
            }
            // Hold the file against modification/deletion throughout verification and installer execution.
            using (var held = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read))
            {
                if (!Convert.ToHexString(await SHA256.HashDataAsync(held)).Equals(hash, StringComparison.OrdinalIgnoreCase))
                    throw new InvalidOperationException("Integridade do pacote não confirmada.");
                string script = "$ErrorActionPreference='Stop'; $s=Get-AuthenticodeSignature -LiteralPath $env:UAI_UPDATE_FILE; if($s.Status -ne 'Valid' -or $null -eq $s.SignerCertificate){exit 2}; $h=[System.Security.Cryptography.SHA256]::Create(); $p=([BitConverter]::ToString($h.ComputeHash($s.SignerCertificate.RawData))).Replace('-',''); if($p -ne $env:UAI_UPDATE_PIN){exit 3}; exit 0";
                var verify = new ProcessStartInfo(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.System), "WindowsPowerShell", "v1.0", "powershell.exe")) { UseShellExecute = false, CreateNoWindow = true };
                verify.ArgumentList.Add("-NoProfile");
                verify.ArgumentList.Add("-NonInteractive");
                verify.ArgumentList.Add("-EncodedCommand");
                verify.ArgumentList.Add(Convert.ToBase64String(Encoding.Unicode.GetBytes(script)));
                verify.Environment["UAI_UPDATE_FILE"] = path;
                verify.Environment["UAI_UPDATE_PIN"] = PublisherSha256;
                using var verifier = Process.Start(verify)!;
                await verifier.WaitForExitAsync().WaitAsync(TimeSpan.FromMinutes(2));
                if (verifier.ExitCode != 0)
                    throw new InvalidOperationException("Assinatura ou editor da atualização não confirmado.");
                State.Log("UPDATE_VERIFIED");
                using var install = Process.Start(new ProcessStartInfo(path) { UseShellExecute = true })!;
                State.Log("UPDATE_INSTALLER_STARTED");
                exitForUpdate();
            }
        }
        finally { try { File.Delete(path); } catch { State.Log("UPDATE_TEMP_CLEANUP_PENDING"); } }
    }
}
