using Microsoft.Web.WebView2.WinForms;
namespace PrinterCollector;

static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        ApplicationConfiguration.Initialize();
        using var mutex = new Mutex(true, "Local\\UaiPrinterCollector-" + Environment.UserName, out bool first);
        if (!first)
        {
            MessageBox.Show("Saia do aplicativo pelo ícone próximo ao relógio antes de continuar.");
            Environment.ExitCode = 2;
            return;
        }
        if (args.Contains("--remove-data"))
        {
            try
            {
                if (Central.Configured)
                {
                    using var central = new Central();
                    central.Unregister().GetAwaiter().GetResult();
                }
                if (Directory.Exists(State.Root))
                    Directory.Delete(State.Root, true);
            }
            catch { MessageBox.Show("Não foi possível remover os dados locais. Feche o aplicativo e tente novamente."); Environment.ExitCode = 2; }
            return;
        }
        Application.Run(new MainForm(args.Contains("--background")));
    }
}
sealed class MainForm : Form
{
    Settings? settings; readonly NotifyIcon tray; readonly Label status = new() { AutoSize = true, MaximumSize = new Size(560, 0) }; readonly Panel content = new() { Dock = DockStyle.Fill, Padding = new Padding(24) }; readonly LocalJournal journal = new(); readonly LocalDelivery delivery; readonly System.Windows.Forms.Timer timer = new() { Interval = 60000 }; readonly Central central = new(); bool quitting, busy; DateTimeOffset retry = DateTimeOffset.MinValue; int failures; string? lastPdf;
    public MainForm(bool background)
    {
        Text = "Uai Relatórios de Impressoras";
        Size = new Size(660, 700);
        MinimumSize = new Size(620, 500);
        StartPosition = FormStartPosition.CenterScreen;
        Font = new Font("Segoe UI", 10);
        Icon = Brand.TrayIcon();
        var logo = Brand.Logo();
        var heading = new Panel {Dock=DockStyle.Top,Height=100,Padding=new Padding(24,16,24,16),BackColor=Color.White};
        heading.Controls.Add(new Label {Text="Uai Relatórios de Impressoras",AutoSize=false,Dock=DockStyle.Fill,TextAlign=ContentAlignment.MiddleLeft,Padding=new Padding(16,0,0,0),Font=new Font("Segoe UI",14,FontStyle.Bold)});
        heading.Controls.Add(new PictureBox {Image=logo,SizeMode=PictureBoxSizeMode.Zoom,Dock=DockStyle.Left,Width=68,AccessibleName="Uai Telecom"});
        Controls.Add(content);
        Controls.Add(heading);
        delivery = new LocalDelivery(journal, new SmtpReportMail(), CaptureReport, () => DateTimeOffset.UtcNow);
        tray = new NotifyIcon { Icon = Icon, Text = "Uai Relatórios", Visible = true };
        var menu = new ContextMenuStrip();
        menu.Items.Add("Abrir Uai Relatórios", null, (_, _) => Open());
        menu.Items.Add("Verificar conexão", null, async (_, _) => await Safe(CheckSchedule));
        menu.Items.Add("Sair", null, (_, _) => { if (MessageBox.Show("A coleta e o envio ficarão pausados até abrir o aplicativo novamente. Sair?", Text, MessageBoxButtons.YesNo) == DialogResult.Yes) { quitting = true; Close(); } });
        tray.ContextMenuStrip = menu;
        tray.DoubleClick += (_, _) => Open();
        Resize += (_, _) => { if (WindowState == FormWindowState.Minimized) MinimizeToTray(); };
        FormClosing += (_, e) => { if (!quitting && e.CloseReason == CloseReason.UserClosing) { e.Cancel = true; MinimizeToTray(); } };
        FormClosed += (_, _) => { timer.Stop(); tray.Dispose(); central.Dispose(); logo.Dispose(); Icon?.Dispose(); };
        Shown += async (_, _) => { try { if (Central.Configured) { CentralHome(); if (background && !Central.NeedsEnrollment) MinimizeToTray(); await Safe(CheckSchedule); } else if (File.Exists(State.SettingsPath)) { settings = State.Load<Settings>(State.SettingsPath); ConfigureCentral(); } else ConfigureCentral(); } catch { SetStatus("Não foi possível ler a configuração protegida. Os dados foram preservados; procure a TI."); content.Controls.Add(status); } };
        timer.Interval = 30000 + Random.Shared.Next(5000);
        timer.Tick += async (_, _) => { if (!busy && DateTimeOffset.UtcNow >= retry) await Safe(CheckSchedule); };
        timer.Start();
    }
    void MinimizeToTray()
    {
        ShowInTaskbar = false;
        Hide();
    }
    void Open()
    {
        WindowState = FormWindowState.Normal;
        ShowInTaskbar = true;
        Show();
        Activate();
    }
    void SetStatus(string text)
    {
        status.Text = text;
        tray.Text = "Uai Relatórios — " + (text.Length > 40 ? text[..40] : text);
    }
    async Task Safe(Func<Task> action)
    {
        if (busy)
        {
            SetStatus("Uma operação está em andamento. Aguarde a conclusão.");
            return;
        }
        busy = true;
        try
        {
            await action();
            failures = 0;
            retry = DateTimeOffset.UtcNow.AddSeconds(Central.Configured ? 30 : 60);
        }
        catch (CaptureFailure e) { failures++; retry = DateTimeOffset.UtcNow.AddMinutes(LocalSchedule.Backoff(failures)); State.Log($"CAPTURE_FAILED code={e.Code}"); SetStatus(e.Message + " [" + e.Code + "]"); }
        catch (Exception e) { failures++; retry = DateTimeOffset.UtcNow.AddMinutes(LocalSchedule.Backoff(failures)); State.Log($"LOCAL_ACTION_FAILED {e.GetType().Name} 0x{e.HResult:X8}"); SetStatus(Central.Configured ? "Não foi possível atualizar a conexão com o painel. O vínculo foi preservado; consulte os logs com a TI." : "Não foi possível concluir o vínculo. Confira IP da impressora, autorização e logs."); }
        finally { busy = false; }
    }
    FlowLayoutPanel Column()
    {
        content.Controls.Clear();
        var p = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, WrapContents = false, AutoScroll = true };
        content.Controls.Add(p);
        return p;
    }
    Button Button(string text, Func<Task> action)
    {
        var b = new Button { Text = text, AutoSize = true, Padding = new Padding(10, 5, 10, 5), Margin = new Padding(0, 10, 0, 0) };
        b.Click += async (_, _) =>
        {
            b.Enabled = false;
            try { await Safe(action); }
            finally { if (!b.IsDisposed) b.Enabled = true; }
        };
        return b;
    }
    void CentralHome()
    {
        var p = Column();
        p.Controls.Add(new Label { Text = Central.NeedsEnrollment ? "Uai Relatórios — ativação pendente" : "Uai Relatórios — computador vinculado", AutoSize = true, Font = new Font(Font, FontStyle.Bold) });
        p.Controls.Add(new Label { Text = "A TI solicita as coletas pelo painel. Mantenha o aplicativo aberto na bandeja.\nServidor: " + Central.Server, AutoSize = true, MaximumSize = new Size(540, 0) });
        if (!Central.NeedsEnrollment)
            p.Controls.Add(new Label { Text = "Vínculo concluído. Não é necessário informar outro código.", AutoSize = true, MaximumSize = new Size(540, 0) });
        p.Controls.Add(new Label { Text = "Versão " + State.Version + " LAB", AutoSize = true });
        p.Controls.Add(status);
        SetStatus("Conectando ao servidor…");
        p.Controls.Add(new Label { Text = "IP da impressora: " + Central.PrinterAddress, AutoSize = true });
        p.Controls.Add(Button("Configurar IP da impressora", () => { ConfigurePrinterAddress(); return Task.CompletedTask; }));
        p.Controls.Add(Button("Verificar conexão", CheckSchedule));
        if (Central.NeedsEnrollment)
            p.Controls.Add(Button("Corrigir autorização de vínculo", () => { ConfigureCentral(); return Task.CompletedTask; }));
    }
    void ConfigurePrinterAddress()
    {
        var p=Column();
        p.Controls.Add(new Label {Text="IP da impressora",AutoSize=true});
        var ip=new TextBox {Width=500,Text=Central.PrinterAddress};
        p.Controls.Add(ip);
        p.Controls.Add(new Label {Text="Alterar o IP mantém o vínculo com a loja. A série e o modelo continuarão sendo verificados em cada coleta.",AutoSize=true,MaximumSize=new Size(540,0)});
        p.Controls.Add(Button("Salvar IP",()=>{Central.ChangePrinter(ip.Text.Trim());CentralHome();SetStatus("IP salvo. O vínculo foi preservado.");return Task.CompletedTask;}));
        p.Controls.Add(Button("Voltar",()=>{CentralHome();return Task.CompletedTask;}));
        p.Controls.Add(status);
    }
    void ConfigureCentral()
    {
        if (Central.Configured && !Central.NeedsEnrollment) { CentralHome(); SetStatus("Este computador já está ativado. Use Verificar conexão; não precisa de outro código."); return; }
        var p = Column();
        p.Controls.Add(new Label { Text = "Vincular esta loja", AutoSize = true, Font = new Font(Font, FontStyle.Bold) });
        p.Controls.Add(new Label { Text = "A TI cadastra a loja no painel e gera uma autorização de uso único. O endereço do servidor já está configurado.", AutoSize = true, MaximumSize = new Size(540, 0) });
        p.Controls.Add(new Label { Text = "IP da impressora", AutoSize = true });
        var ip = new TextBox { Width = 500, Text = settings?.Printer ?? "" };
        p.Controls.Add(ip);
        p.Controls.Add(new Label { Text = "Token de ativação (gerado no painel)", AutoSize = true });
        var token = new TextBox { Width = 500, UseSystemPasswordChar = true, MaxLength = 100 };
        p.Controls.Add(token);
        p.Controls.Add(Button("Vincular ao painel", async () =>
        {
            using var view = new WebView2();
            using var capture = new Capture(view, ip.Text.Trim());
            if (token.Text.Trim().Length < 20)
                throw new CaptureFailure("ACTIVATION_INPUT_INVALID", "Informe a autorização completa gerada pela TI no painel.");
            if (Central.Configured)
                Central.ReplacePendingToken(ip.Text.Trim(), token.Text.Trim());
            else
                Central.Prepare(ip.Text.Trim(), token.Text.Trim());
            token.Clear();
            CentralHome();
            await CheckSchedule();
        }));
        p.Controls.Add(status);
    }
    void Configure()
    {
        var p = Column();
        p.Controls.Add(new Label { Text = "Configurar esta loja", Font = new Font(Font, FontStyle.Bold), AutoSize = true });
        p.Controls.Add(new Label { Text = "Sem painel, servidor central ou token de ativação.", AutoSize = true });
        TextBox Field(string title, string value = "", bool secret = false)
        {
            p.Controls.Add(new Label { Text = title, AutoSize = true, Margin = new Padding(0, 10, 0, 2) });
            var f = new TextBox { Width = 540, Text = value, UseSystemPasswordChar = secret, MaxLength = 254 };
            p.Controls.Add(f);
            return f;
        }
        var store = Field("Nome da loja", settings?.Store ?? "");
        var printer = Field("IP da impressora", settings?.Printer ?? "");
        var serial = Field("Número de série da Lexmark MX511de", settings?.Serial ?? "");
        var host = Field("Servidor de e-mail SMTP (não é um servidor nosso)", settings?.SmtpHost ?? "");
        var port = Field("Porta: 587 (STARTTLS) ou 465 (TLS)", (settings?.SmtpPort ?? 587).ToString());
        var user = Field("Usuário do e-mail", settings?.SmtpUser ?? "");
        var password = Field(settings == null ? "Senha de aplicativo do e-mail" : "Senha de aplicativo (vazio mantém a senha salva)", "", true);
        var from = Field("E-mail remetente", settings?.From ?? "");
        var recipient = Field("E-mail destinatário", settings?.Recipient ?? "");
        var day = Field("Dia do envio (1–31; ajustado ao último dia do mês)", (settings?.Day ?? 1).ToString());
        var hour = Field("Hora do envio, horário de Brasília (0–23)", (settings?.Hour ?? 9).ToString());
        var enabled = new CheckBox { Text = "Autorizar envio mensal automático para este destinatário", Checked = settings?.Enabled ?? false, AutoSize = true, Margin = new Padding(0, 16, 0, 8) };
        p.Controls.Add(enabled);
        p.Controls.Add(Button("Salvar configuração", () =>
        {
            if (string.IsNullOrWhiteSpace(store.Text) || string.IsNullOrWhiteSpace(serial.Text))
                throw new ArgumentException();
            var s = new Settings(printer.Text.Trim(), store.Text.Trim(), serial.Text.Trim(), SmtpHost: host.Text.Trim(), SmtpPort: int.Parse(port.Text), SmtpUser: user.Text.Trim(), SmtpPassword: password.Text.Length == 0 ? settings?.SmtpPassword ?? "" : password.Text, From: from.Text.Trim(), Recipient: recipient.Text.Trim(), Day: int.Parse(day.Text), Hour: int.Parse(hour.Text), Enabled: enabled.Checked);
            using var v = new WebView2();
            using var c = new Capture(v, s.Printer);
            LocalSchedule.LatestDue(DateTimeOffset.UtcNow, s.Day, s.Hour);
            if (s.Enabled)
            {
                SmtpReportMail.Validate(s);
                if (MessageBox.Show("Autoriza o envio automático de PDFs para " + s.Recipient + "? Se a data deste mês já passou, o envio ficará pendente para agora.", Text, MessageBoxButtons.YesNo) != DialogResult.Yes)
                    return Task.CompletedTask;
            }
            var j = journal.Load();
            if (j.Pending != null && settings != null && (s.Printer != settings.Printer || s.Serial != settings.Serial || s.Recipient != settings.Recipient || s.Store != settings.Store))
            {
                MessageBox.Show("Existe uma entrega pendente. Resolva-a antes de trocar a impressora, loja ou destinatário.");
                return Task.CompletedTask;
            }
            if (settings != null && s.Serial != settings.Serial)
                j = j with
                {
                    LastCounter = null
                };
            journal.Save(j);
            State.Save(State.SettingsPath, s);
            settings = s;
            password.Clear();
            Home();
            SetStatus("Configuração salva. " + (s.Enabled ? "Agendamento habilitado." : "Envio desativado; você já pode coletar o PDF."));
            return Task.CompletedTask;
        }));
        p.Controls.Add(status);
    }
    void Home()
    {
        var p = Column();
        p.Controls.Add(new Label { Text = "Relatórios da impressora", Font = new Font(Font.FontFamily, 18, FontStyle.Bold), AutoSize = true });
        p.Controls.Add(new Label { Text = settings!.Store + "\nImpressora: " + settings.Printer + "\nVersão " + State.Version + " LAB — modo local", AutoSize = true, Margin = new Padding(0, 12, 0, 12) });
        p.Controls.Add(status);
        SetStatus(journal.Load().LastResult);
        p.Controls.Add(Button("Vincular esta loja ao painel", () => { ConfigureCentral(); return Task.CompletedTask; }));
        p.Controls.Add(Button("Coletar PDF agora (sem enviar e-mail)", CollectOnly));
        p.Controls.Add(Button("Abrir pasta de relatórios", () => { string dir = Path.Combine(State.Root, "reports"); Directory.CreateDirectory(dir); System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(dir) { UseShellExecute = true }); return Task.CompletedTask; }));
        p.Controls.Add(Button("Verificar agendamento", CheckSchedule));
        p.Controls.Add(Button("Configurações", () => { Configure(); return Task.CompletedTask; }));
        p.Controls.Add(Button("Conferir entrega incerta", () => { var j = journal.Load(); if (j.Pending?.Status is not ("UNKNOWN" or "SENDING")) { MessageBox.Show("Não existe entrega incerta."); return Task.CompletedTask; } var answer = MessageBox.Show("Confira a caixa de destino. A mensagem chegou?\nSim: marcar como entregue.\nNão: autorizar nova tentativa (pode duplicar se já foi entregue).\nCancelar: manter bloqueado.", Text, MessageBoxButtons.YesNoCancel); if (answer != DialogResult.Cancel) { delivery.ResolveUnknown(answer == DialogResult.Yes); SetStatus(journal.Load().LastResult); State.Log("DELIVERY_MANUALLY_RESOLVED"); } return Task.CompletedTask; }));
        p.Controls.Add(Button("Instalar atualização a partir de arquivo", () => Updater.Run(() => { quitting = true; Application.Exit(); })));
        p.Controls.Add(new Label { Text = "O envio exige PC ligado, usuário conectado e internet. Ao voltar, o app verifica agendamentos atrasados e informa a data real da coleta.", MaximumSize = new Size(540, 0), AutoSize = true, Margin = new Padding(0, 20, 0, 0) });
    }
    async Task<Reading> CaptureReport(Settings s)
    {
        SetStatus("Coletando relatório da impressora…");
        using var view = new WebView2 { Size = new Size(800, 900), Visible = false };
        Controls.Add(view);
        _ = view.Handle;
        using var capture = new Capture(view, s.Printer);
        await capture.Initialize();
        var r = await capture.Run(s);
        lastPdf = r.path;
        State.Log("LOCAL_PDF_CREATED");
        return r.reading;
    }
    async Task CollectOnly()
    {
        if (Central.Configured)
            await CheckSchedule();
        else
            ConfigureCentral();
    }
    async Task CheckSchedule()
    {
        if (Central.Configured)
        {
            bool enrolling = Central.NeedsEnrollment;
            try { await central.Tick(CaptureReport, SetStatus); }
            finally
            {
                if (enrolling && !Central.NeedsEnrollment)
                {
                    string current = status.Text;
                    CentralHome();
                    SetStatus(current);
                }
            }
            return;
        }
        SetStatus("Vincule esta loja ao painel para habilitar as coletas. Nenhum e-mail local será enviado.");
    }
}
