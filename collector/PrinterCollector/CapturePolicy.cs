namespace PrinterCollector;

// Shared policy for top-level navigation and resource loading: never loosen one without the other.
sealed class CapturePolicy(Uri printer)
{
    public const string LocalHost = "report.uai.invalid";
    public string? RenderUrl { get; private set; }
    public bool IsRendering => RenderUrl != null;
    public string BeginRender(Guid id) => RenderUrl = $"https://{LocalHost}/{id:N}.html";
    public bool Allowed(string value)
    {
        if (!Uri.TryCreate(value, UriKind.Absolute, out var uri) || uri.UserInfo.Length != 0) return false;
        if (IsRendering) return string.Equals(uri.AbsoluteUri, RenderUrl, StringComparison.Ordinal);
        return uri.Scheme == printer.Scheme && uri.Host == printer.Host && uri.Port == printer.Port;
    }
    public bool ResourceAllowed(string method, string uri) => method == "GET" && Allowed(uri);
}

// A late completion from the printer must not finish the local document's navigation.
sealed class NavigationAttempt(string target)
{
    ulong? id;
    public void Start(string uri, ulong navigationId) { if(id == null && uri == target) id = navigationId; }
    public bool Matches(ulong navigationId) => id != null && id == navigationId;
}

sealed class CaptureFailure(string code, string message) : Exception(message)
{
    public string Code { get; } = code;
}
