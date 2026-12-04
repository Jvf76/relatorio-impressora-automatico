using System.Security.Cryptography;
namespace PrinterCollector;

public static class UpdatePolicy
{
    public static bool Newer(string offered, string installed) => Version.TryParse(offered, out var next) && Version.TryParse(installed, out var current) && next > current;
    public static bool Package(string url, long size, string hash) => Uri.TryCreate(url, UriKind.Absolute, out var u) && u.Scheme == "https" && u.UserInfo == "" && u.Fragment == "" && size > 0 && size <= 536870912 && System.Text.RegularExpressions.Regex.IsMatch(hash, "^[a-fA-F0-9]{64}$");
    public static bool Publisher(string status, string expected, string actual) => status == "Valid" && expected.Length == 64 && string.Equals(expected, actual, StringComparison.OrdinalIgnoreCase);
    public static bool Digest(byte[] bytes, string expected) => Convert.ToHexString(SHA256.HashData(bytes)).Equals(expected, StringComparison.OrdinalIgnoreCase);
}
