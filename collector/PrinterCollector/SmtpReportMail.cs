using MailKit;
using MailKit.Net.Smtp;
using MailKit.Security;
using MimeKit;
namespace PrinterCollector;

sealed class SmtpReportMail : IReportMail
{
    public static void Validate(Settings s)
    {
        if (string.IsNullOrWhiteSpace(s.SmtpHost) || s.SmtpHost.Contains('/') || s.SmtpPort is not (465 or 587))
            throw new ArgumentException("Informe SMTP e porta 465 ou 587.");
        if (!MailboxAddress.TryParse(s.From, out _) || !MailboxAddress.TryParse(s.Recipient, out _))
            throw new ArgumentException("Confira remetente e destinatário.");
        if (string.IsNullOrWhiteSpace(s.SmtpUser) || string.IsNullOrWhiteSpace(s.SmtpPassword))
            throw new ArgumentException("Informe usuário e senha de aplicativo do e-mail.");
    }
    public async Task Send(Settings s, PendingDelivery job, Action beforeTransmission)
    {
        Validate(s);
        using var timeout = new CancellationTokenSource(TimeSpan.FromMinutes(2));
        var ct = timeout.Token;
        using var smtp = new SmtpClient { Timeout = 30000 };
        // Explicit TLS required: no opportunistic fallback, custom certificate callback or protocol log.
        await smtp.ConnectAsync(s.SmtpHost, s.SmtpPort, s.SmtpPort == 465 ? SecureSocketOptions.SslOnConnect : SecureSocketOptions.StartTls, ct);
        await smtp.AuthenticateAsync(s.SmtpUser, s.SmtpPassword, ct);
        using var message = new MimeMessage();
        message.From.Add(MailboxAddress.Parse(s.From));
        message.To.Add(MailboxAddress.Parse(s.Recipient));
        message.MessageId = job.Id + "@uai-relatorios.local";
        message.Subject = $"Relatório de impressora — {s.Store} — agendamento {job.Period}";
        var body = new BodyBuilder { TextBody = $"Loja: {s.Store}\nImpressora: {job.Reading.Model}, série {job.Reading.Serial}\nContador acumulado: {job.Reading.Counter}\nColeta real: {LocalSchedule.Brazil(job.Reading.CollectedAt):dd/MM/yyyy HH:mm:ss zzz}\nAgendamentos pendentes desde: {job.MissedFrom}.\nEste documento informa a leitura atual; não reconstrói contadores de meses anteriores nem representa consumo mensal." };
        var pdf = Convert.FromBase64String(job.Reading.PdfBase64);
        if (pdf.Length > 3 * 1024 * 1024)
            throw new InvalidOperationException("PDF excede o limite.");
        body.Attachments.Add("relatorio-impressora.pdf", pdf, new ContentType("application", "pdf"));
        message.Body = body.ToMessageBody();
        beforeTransmission();
        var result = await smtp.SendAsync(message, ct);
        if (result.AcceptedRecipients.Count != 1)
            throw new InvalidOperationException("Destinatário não confirmado pelo SMTP.");
        // Server acceptance is recorded by caller; QUIT failure cannot make an accepted send retry.
        try
        {
            await smtp.DisconnectAsync(true, ct);
        }
        catch { State.Log("SMTP_QUIT_FAILED_AFTER_ACCEPTANCE"); }
    }
}
