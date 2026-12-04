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
    public static async Task Run(Action exitForUpdate)
    {
        if (PublisherSha256.Length != 64)
        {
            MessageBox.Show("Atualizações ainda não foram habilitadas pela TI. É necessário assinar os pacotes e configurar o certificado do editor na distribuição inicial.", "Atualização segura");
            return;
        }
        using var picker = new OpenFileDialog { Filter = "Instalador assinado (*.exe)|*.exe", CheckFileExists = true };
        if (picker.ShowDialog() != DialogResult.OK)
            return;
        string selected = picker.FileName;
        long size = new FileInfo(selected).Length;
        if (size < 1 || size > 536870912)
            throw new InvalidOperationException("Tamanho de pacote inválido.");
        string dir = Path.Combine(State.Root, "updates");
        Directory.CreateDirectory(dir);
        string path = Path.Combine(dir, Guid.NewGuid() + ".exe");
        try
        {
            using (var input = new FileStream(selected, FileMode.Open, FileAccess.Read, FileShare.Read))
            using (var output = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                byte[] buffer = new byte[65536];
                long total = 0;
                int read;
                while ((read = await input.ReadAsync(buffer)) > 0)
                {
                    total += read;
                    if (total > size)
                        throw new InvalidOperationException("Pacote alterado durante cópia.");
                    await output.WriteAsync(buffer.AsMemory(0, read));
                }
                if (total != size)
                    throw new InvalidOperationException("Pacote incompleto.");
            }
            // Hold the file against modification/deletion throughout verification and installer execution.
            using (var held = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read))
            {
                string hash = Convert.ToHexString(await SHA256.HashDataAsync(held));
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
                var info = FileVersionInfo.GetVersionInfo(path);
                if (info.ProductName != "Uai Relatórios de Impressoras")
                    throw new InvalidOperationException("O pacote pertence a outro produto.");
                string version = $"{info.ProductMajorPart}.{info.ProductMinorPart}.{info.ProductBuildPart}";
                if (!UpdatePolicy.Newer(version, State.Version))
                    throw new InvalidOperationException("O pacote não é mais recente.");
                if (MessageBox.Show($"Instalar a versão {version}?\nSHA-256: {hash}\nA configuração local será preservada.", "Atualização verificada", MessageBoxButtons.YesNo) != DialogResult.Yes)
                    return;
                State.Log("UPDATE_VERIFIED");
                using var install = Process.Start(new ProcessStartInfo(path) { UseShellExecute = true })!;
                State.Log("UPDATE_INSTALLER_STARTED");
                exitForUpdate();
            }
        }
        finally { try { File.Delete(path); } catch { State.Log("UPDATE_TEMP_CLEANUP_PENDING"); } }
    }
}
