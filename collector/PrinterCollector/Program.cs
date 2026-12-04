using System.Reflection;
using Microsoft.Web.WebView2.WinForms;
namespace PrinterCollector;

static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        ApplicationConfiguration.Initialize();
        if (args.Contains("--remove-data"))
        {
            try
            {
                RemoveData().GetAwaiter().GetResult();
            }
            catch { MessageBox.Show("Não foi possível revogar o coletor. Confira conexão e certificado do servidor e tente novamente. Os dados foram preservados."); Environment.ExitCode = 2; }
            return;
        }
        using var mutex = new Mutex(true, "Local\\UaiPrinterCollector-" + Environment.UserName, out bool first);
        if (!first)
        {
            MessageBox.Show("O coletor já está aberto perto do relógio do Windows.");
            return;
        }
        Application.Run(new MainForm(args.Contains("--background")));
    }
    static async Task RemoveData()
    {
        using var mutex = new Mutex(true, "Local\\UaiPrinterCollector-" + Environment.UserName, out bool first);
        if (!first)
            throw new InvalidOperationException("EXIT_TRAY_FIRST");
        if (File.Exists(State.SettingsPath))
        {
            var s = State.Load<Settings>(State.SettingsPath);
            if (s.CollectorId != null)
                try
                {
                    await State.Post(s, "api/collector/unregister", new
                    {
                    });
                }
                catch (UnauthorizedAccessException) {/* Already revoked. */}
        }
        if (Directory.Exists(State.Root))
            Directory.Delete(State.Root, true);
    }
}
sealed class MainForm : Form
{
    Settings? settings; readonly NotifyIcon tray; readonly Label status = new() { AutoSize = true, MaximumSize = new Size(560, 0) }; readonly Panel content = new() { Dock = DockStyle.Fill, Padding = new Padding(24) }; bool quitting, busy; string? lastPdf; DateTime next = DateTime.MinValue; int failures; int networkFailures; readonly System.Windows.Forms.Timer timer = new() { Interval = 60000 };
    public MainForm(bool background)
    {
        Text = "Uai Relatórios de Impressoras";
        Size = new Size(640, 470);
        MinimumSize = Size;
        StartPosition = FormStartPosition.CenterScreen;
        Font = new Font("Segoe UI", 10);
        Icon = SystemIcons.Application;
        Controls.Add(content);
        tray = new NotifyIcon { Icon = Icon, Text = "Uai Relatórios", Visible = true };
        var menu = new ContextMenuStrip();
        menu.Items.Add("Abrir Uai Relatórios", null, (_, _) => Open());
        menu.Items.Add("Coletar agora", null, async (_, _) => await Collect());
        menu.Items.Add("Verificar atualização", null, async (_, _) => { try { await CheckUpdate(); } catch { SetStatus("Atualização não concluída. Confira conexão e assinatura com a TI."); State.Log("UPDATE_FAILED"); } });
        menu.Items.Add("Sair", null, (_, _) => { if (MessageBox.Show("A coleta ficará pausada até abrir o aplicativo novamente. Sair?", Text, MessageBoxButtons.YesNo) == DialogResult.Yes) { quitting = true; Close(); } });
        tray.ContextMenuStrip = menu;
        tray.DoubleClick += (_, _) => Open();
        FormClosing += (_, e) => { if (!quitting && e.CloseReason == CloseReason.UserClosing) { e.Cancel = true; Hide(); } };
        FormClosed += (_, _) => { timer.Stop(); tray.Dispose(); };
        Shown += async (_, _) => { try { if (File.Exists(State.SettingsPath)) { settings = State.Load<Settings>(State.SettingsPath); if (settings.CollectorId == null) await Activate(settings); Home(); if (background) Hide(); await Collect(); } else Setup(); } catch { status.Text = "Não foi possível recuperar o cadastro. Confira conexão ou procure a TI. Os dados locais foram preservados."; content.Controls.Add(status); if (settings?.CollectorId == null && settings != null) Pending(); } };
        timer.Tick += async (_, _) => { if (settings?.CollectorId == null || busy) return; try { if (DateTime.UtcNow >= next) await Collect(); else await Heartbeat(); } catch (UnauthorizedAccessException) { timer.Stop(); SetStatus("Cadastro revogado. Procure a TI."); State.Log("REVOKED"); } catch { networkFailures = Math.Min(5, networkFailures + 1); timer.Interval = (int)TimeSpan.FromMinutes(Math.Pow(2, networkFailures)).TotalMilliseconds; SetStatus("Sem comunicação. Nova tentativa automática agendada."); State.Log("SERVER_UNAVAILABLE"); } };
        timer.Start();
    }
    void Open()
    {
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
    }
    void SetStatus(string text)
    {
        status.Text = text;
        tray.Text = "Uai Relatórios — " + (text.Length > 40 ? text[..40] : text);
    }
    FlowLayoutPanel Column()
    {
        content.Controls.Clear();
        var p = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, WrapContents = false, AutoScroll = true };
        content.Controls.Add(p);
        return p;
    }
    Button Button(string title, Func<Task> action)
    {
        var b = new Button { Text = title, AutoSize = true, Padding = new Padding(10, 4, 10, 4), Margin = new Padding(0, 10, 12, 0) };
        b.Click += async (_, _) => { b.Enabled = false; try { await action(); } catch (Exception e) { State.Log("ACTION_FAILED"); SetStatus(e is HttpRequestException ? "Não foi possível conectar. Confira rede e certificado TLS." : e.Message); } finally { b.Enabled = true; } };
        return b;
    }
    void Setup()
    {
        var p = Column();
        p.Controls.Add(new Label { Text = "Vincular a impressora desta loja", AutoSize = true, Font = new Font(Font, FontStyle.Bold) });
        TextBox Field(string title, bool secret = false)
        {
            p.Controls.Add(new Label { Text = title, AutoSize = true, Margin = new Padding(0, 10, 0, 2) });
            var f = new TextBox { Width = 540, UseSystemPasswordChar = secret };
            p.Controls.Add(f);
            return f;
        }
        var server = Field("Servidor HTTPS fornecido pela TI");
        var printer = Field("IP da impressora");
        var store = Field("Nome da loja");
        var token = Field("Código de ativação (usado uma vez)", true);
        p.Controls.Add(Button("Ativar coletor", async () => { var candidate = new Settings(server.Text.Trim().TrimEnd('/') + "/", printer.Text.Trim(), store.Text.Trim(), Guid.NewGuid(), State.NewSecret(), token.Text.Trim()); using var check = State.Client(candidate, false); using var v = new WebView2(); using var cap = new Capture(v, candidate.Printer); State.Save(State.SettingsPath, candidate); settings = candidate; try { await Activate(candidate); } catch { Pending(); throw; } token.Clear(); Home(); await Collect(); }));
        p.Controls.Add(status);
    }
    async Task Activate(Settings s)
    {
        var result = await State.Post(s, "api/collector/activate", new
        {
            token = s.Token,
            installationId = s.InstallationId,
            secret = s.Secret
        }, false);
        settings = s with
        {
            CollectorId = result.GetProperty("id").GetGuid(),
            Token = null
        };
        State.Save(State.SettingsPath, settings);
        State.Log("ACTIVATED");
    }

    void Pending()
    {
        var p = Column();
        p.Controls.Add(new Label { Text = "Ativação pendente", AutoSize = true });
        p.Controls.Add(new Label { Text = "Tente recuperar a ativação. Se o token expirou, solicite outro à TI.", AutoSize = true });
        var token = new TextBox { Width = 500, UseSystemPasswordChar = true, PlaceholderText = "Novo token (somente se necessário)" };
        p.Controls.Add(token);
        p.Controls.Add(Button("Retomar ativação", async () => { if (!string.IsNullOrWhiteSpace(token.Text)) { settings = settings! with { Token = token.Text.Trim() }; State.Save(State.SettingsPath, settings); } await Activate(settings!); token.Clear(); Home(); await Collect(); }));
        p.Controls.Add(status);
    }
    void Home()
    {
        var p = Column();
        p.Controls.Add(new Label { Text = "Relatórios da impressora", Font = new Font(Font.FontFamily, 18, FontStyle.Bold), AutoSize = true });
        p.Controls.Add(new Label { Text = settings!.Store + "\nImpressora: " + settings.Printer + "\nVersão: " + State.Version + " LAB", AutoSize = true, Margin = new Padding(0, 12, 0, 12) });
        p.Controls.Add(status);
        p.Controls.Add(Button("Coletar agora", Collect));
        p.Controls.Add(Button("Abrir último PDF", () => { if (lastPdf != null) System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(lastPdf) { UseShellExecute = true }); else SetStatus("Nenhum PDF coletado nesta execução."); return Task.CompletedTask; }));
        p.Controls.Add(Button("Verificar atualização", CheckUpdate));
        p.Controls.Add(new Label { Text = "A coleta continua na bandeja enquanto este usuário estiver conectado ao Windows.", AutoSize = true, MaximumSize = new Size(540, 0), Margin = new Padding(0, 20, 0, 0) });
    }
    async Task Heartbeat()
    {
        var h = await State.Post(settings!, "api/collector/heartbeat", new
        {
            version = State.Version
        });
        settings = settings! with
        {
            Store = h.GetProperty("store").GetString()!,
            Model = h.GetProperty("model").GetString()!,
            Serial = h.GetProperty("serial").GetString()!
        };
        State.Save(State.SettingsPath, settings);
        networkFailures = 0;
        timer.Interval = 60000 + Random.Shared.Next(10000);
    }
    async Task Collect()
    {
        if (busy || settings?.CollectorId == null)
            return;
        busy = true;
        try
        {
            SetStatus("Coletando relatório…");
            try
            {
                await Heartbeat();
            }
            catch (UnauthorizedAccessException) { throw; }
            catch { if (string.IsNullOrEmpty(settings!.Serial)) throw; State.Log("COLLECTING_WITH_CACHED_IDENTITY"); }
            try
            {
                await State.Flush(settings!);
            }
            catch (UnauthorizedAccessException) { throw; }
            catch { State.Log("QUEUE_UPLOAD_DEFERRED"); }
            using var view = new WebView2 { Size = new Size(800, 900), Visible = false };
            Controls.Add(view);
            using var capture = new Capture(view, settings!.Printer);
            await capture.Initialize();
            var result = await capture.Run(settings);
            State.Enqueue(result.reading);
            lastPdf = result.path;
            await State.Flush(settings);
            SetStatus("Coleta enviada: " + result.reading.Counter.ToString("N0") + " lados monocromáticos.");
            State.Log("COLLECTION_OK");
            failures = 0;
            next = DateTime.UtcNow.AddMinutes(60 + Random.Shared.Next(5));
        }
        catch (UnauthorizedAccessException) { SetStatus("Cadastro revogado. Procure a TI para reativar."); timer.Stop(); State.Log("REVOKED"); }
        catch (Exception e) { failures = Math.Min(5, failures + 1); next = DateTime.UtcNow.AddMinutes(Math.Pow(2, failures)); SetStatus("Coleta não concluída. Confira impressora/rede. Tentaremos novamente."); State.Log($"COLLECTION_FAILED {e.GetType().Name} 0x{e.HResult:X8}"); }
        finally { busy = false; }
    }
    async Task CheckUpdate()
    {
        if (settings?.CollectorId == null)
        {
            SetStatus("Ative o coletor antes de verificar atualizações.");
            return;
        }
        await Updater.Run(settings, () => { quitting = true; Application.Exit(); });
    }
}
