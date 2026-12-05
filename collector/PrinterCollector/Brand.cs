using System.Reflection;
using System.Runtime.InteropServices;
namespace PrinterCollector;

static class Brand
{
    public static Bitmap Logo()
    {
        using var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("PrinterCollector.Assets.uai-telecom.jpg")
            ?? throw new InvalidOperationException("BRAND_RESOURCE_MISSING");
        using var image = Image.FromStream(stream);
        return new Bitmap(image);
    }
    public static Icon TrayIcon()
    {
        using var original = Logo();
        using var small = new Bitmap(original, new Size(32, 32));
        var handle = small.GetHicon();
        try { using var icon = Icon.FromHandle(handle); return (Icon)icon.Clone(); }
        finally { DestroyIcon(handle); }
    }
    [DllImport("user32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    static extern bool DestroyIcon(IntPtr handle);
}
