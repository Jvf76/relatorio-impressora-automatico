namespace PrinterCollector;

record Settings(string Printer, string Store, string Serial, string Model = "Lexmark MX511de",
    string SmtpHost = "", int SmtpPort = 587, string SmtpUser = "", string SmtpPassword = "",
    string From = "", string Recipient = "", int Day = 1, int Hour = 9, bool Enabled = false);
record Reading(Guid Id, DateTimeOffset CollectedAt, string Serial, string Model, long Counter, string Field, string PdfBase64);
record PendingDelivery(Guid Id, string Period, string MissedFrom, Reading Reading, string Status, int Attempts = 0, DateTimeOffset? RetryAt = null);
record Journal(string NextMonth, PendingDelivery? Pending = null, string LastResult = "Nenhum envio", long? LastCounter = null);
interface IJournalStore
{
    Journal Load(); void Save(Journal journal);
}
interface IReportMail
{
    Task Send(Settings settings, PendingDelivery job, Action beforeTransmission);
}
static class LocalSchedule
{
    public static DateTimeOffset Brazil(DateTimeOffset utc) => TimeZoneInfo.ConvertTime(utc, TimeZoneInfo.FindSystemTimeZoneById(TimeZoneInfo.TryFindSystemTimeZoneById("America/Sao_Paulo", out _) ? "America/Sao_Paulo" : "E. South America Standard Time"));
    public static string Month(DateTimeOffset now) => Brazil(now).ToString("yyyy-MM");
    public static string LatestDue(DateTimeOffset now, int day, int hour)
    {
        if (day is < 1 or > 31 || hour is < 0 or > 23)
            throw new ArgumentException("Agendamento inválido.");
        var local = Brazil(now);
        var month = new DateTime(local.Year, local.Month, 1);
        var due = month.AddDays(Math.Min(day, DateTime.DaysInMonth(local.Year, local.Month)) - 1).AddHours(hour);
        return (local.DateTime >= due ? month : month.AddMonths(-1)).ToString("yyyy-MM");
    }
    public static string After(string month) => DateTime.ParseExact(month, "yyyy-MM", System.Globalization.CultureInfo.InvariantCulture).AddMonths(1).ToString("yyyy-MM");
    public static int Backoff(int attempts) => (int)Math.Min(60, Math.Pow(2, Math.Clamp(attempts, 1, 6)));
}
sealed class LocalDelivery(IJournalStore store, IReportMail mail, Func<Settings, Task<Reading>> collect, Func<DateTimeOffset> clock)
{
    public async Task Tick(Settings settings)
    {
        if (!settings.Enabled)
            return;
        var j = store.Load();
        if (j.Pending?.Status == "SENDING")
        {
            store.Save(j with
            {
                Pending = j.Pending with
                {
                    Status = "UNKNOWN"
                },
                LastResult = "Entrega incerta: confira o destinatário antes de repetir."
            });
            return;
        }
        if (j.Pending?.Status == "UNKNOWN")
            return;
        var latest = LocalSchedule.LatestDue(clock(), settings.Day, settings.Hour);
        if (j.Pending == null)
        {
            if (string.CompareOrdinal(j.NextMonth, latest) > 0)
                return;
            var reading = await collect(settings);
            if (reading.Model != settings.Model || reading.Serial != settings.Serial)
                throw new InvalidOperationException("Identidade da impressora divergente.");
            if (j.LastCounter is long old && reading.Counter < old)
                throw new InvalidOperationException("Contador diminuiu. Confira a impressora com a TI.");
            j = j with
            {
                Pending = new PendingDelivery(Guid.NewGuid(), latest, j.NextMonth, reading, "PREPARED")
            };
            store.Save(j);
        }
        var job = j.Pending!;
        if (job.RetryAt > clock())
            return;
        if (string.CompareOrdinal(job.Period, latest) < 0)
        {
            job = job with
            {
                Period = latest
            };
            j = j with
            {
                Pending = job
            };
            store.Save(j);
        }
        // A late retry uses a fresh reading, never falsely dates a past measurement.
        if (clock() - job.Reading.CollectedAt > TimeSpan.FromHours(24))
        {
            var reading = await collect(settings);
            if (reading.Model != settings.Model || reading.Serial != settings.Serial || reading.Counter < job.Reading.Counter)
                throw new InvalidOperationException("Confira identidade e contador antes do envio.");
            job = job with
            {
                Reading = reading
            };
            j = j with
            {
                Pending = job
            };
            store.Save(j);
        }
        bool transmitting = false;
        try
        {
            await mail.Send(settings, job, () => { j = j with { Pending = job with { Status = "SENDING" } }; store.Save(j); transmitting = true; });
            if (!transmitting)
                throw new InvalidOperationException("Transporte não confirmou a etapa de transmissão.");
            store.Save(j with
            {
                NextMonth = LocalSchedule.After(job.Period),
                Pending = null,
                LastCounter = job.Reading.Counter,
                LastResult = "Aceito pelo SMTP em " + LocalSchedule.Brazil(clock()).ToString("dd/MM/yyyy HH:mm")
            });
        }
        catch
        {
            store.Save(j with
            {
                Pending = job with
                {
                    Status = transmitting ? "UNKNOWN" : "PREPARED",
                    Attempts = job.Attempts + 1,
                    RetryAt = clock().AddMinutes(LocalSchedule.Backoff(job.Attempts + 1))
                },
                LastResult = transmitting ? "Entrega incerta: confira o destinatário antes de repetir." : "Falha antes do envio. Nova tentativa agendada."
            });
            throw;
        }
    }
    public void ResolveUnknown(bool delivered)
    {
        var j = store.Load();
        var job = j.Pending;
        if (job?.Status != "UNKNOWN" && job?.Status != "SENDING")
            throw new InvalidOperationException("Não existe entrega incerta.");
        store.Save(delivered ? j with
        {
            NextMonth = LocalSchedule.After(job.Period),
            Pending = null,
            LastCounter = job.Reading.Counter,
            LastResult = "Entrega confirmada pelo usuário"
        } : j with
        {
            Pending = job with
            {
                Status = "PREPARED",
                RetryAt = null
            },
            LastResult = "Reenvio autorizado pelo usuário"
        });
    }
}
