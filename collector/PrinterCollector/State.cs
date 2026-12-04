using System.Security.Cryptography;
using System.Text.Json;
namespace PrinterCollector;

static class State
{
    public static string Version => System.Reflection.Assembly.GetExecutingAssembly().GetName().Version!.ToString(3);
    public static readonly string Root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "UaiRelatorios");
    public static string SettingsPath => Path.Combine(Root, "standalone-settings.bin");
    public static void Save<T>(string path, T value)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var bytes = ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(value), null, DataProtectionScope.CurrentUser);
        using (var stream = new FileStream(path + ".new", FileMode.Create, FileAccess.Write, FileShare.None, 4096, FileOptions.WriteThrough))
        {
            stream.Write(bytes);
            stream.Flush(true);
        }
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
}
sealed class LocalJournal : IJournalStore
{
    readonly string path = Path.Combine(State.Root, "monthly.bin");
    public Journal Load() => File.Exists(path) ? State.Load<Journal>(path) : new Journal(LocalSchedule.Month(DateTimeOffset.UtcNow));
    public void Save(Journal journal) => State.Save(path, journal);
}
