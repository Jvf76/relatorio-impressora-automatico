using PrinterCollector;
static class CaptureTests
{
 public static int Run(string? fixturePath){int n=0;void Check(bool ok){n++;if(!ok)throw new Exception("Capture regression "+n+" failed");}
 var origin=new Uri("http://192.168.1.20/");var p=new CapturePolicy(origin);
 Check(p.Allowed("http://192.168.1.20/cgi-bin/report.html"));Check(!p.Allowed("https://outside.example/"));Check(!p.Allowed("http://192.168.1.21/"));Check(!p.Allowed("http://192.168.1.20:8080/"));Check(!p.ResourceAllowed("POST",origin.AbsoluteUri));Check(!p.Allowed("file:///C:/secret"));Check(!p.Allowed("about:blank"));Check(!p.Allowed("data:text/html;base64,PHRlc3Q+"));
 string url=p.BeginRender(Guid.Parse("11111111-1111-1111-1111-111111111111"));Check(p.Allowed(url));Check(p.ResourceAllowed("GET",url));Check(!p.ResourceAllowed("POST",url));Check(!p.Allowed(origin.AbsoluteUri));Check(!p.Allowed("https://report.uai.invalid/other.html"));Check(!p.Allowed(url+"?extra=true"));Check(!p.Allowed(url.Replace("https:","http:")));Check(!p.Allowed(url.Replace("report.uai.invalid","user@report.uai.invalid")));
 var nav=new NavigationAttempt(url);Check(!nav.Matches(1));nav.Start(origin.AbsoluteUri,1);Check(!nav.Matches(1));nav.Start(url,2);Check(nav.Matches(2));Check(!nav.Matches(1));nav.Start(url,3);Check(!nav.Matches(3));Check(nav.Matches(2));
 // Reproduce the old mismatch without claiming this is a Windows navigation trace.
 bool LegacyAllowed(string uri)=>Uri.TryCreate(uri,UriKind.Absolute,out var u)&&u.Scheme==origin.Scheme&&u.Host==origin.Host&&u.Port==origin.Port;
 Check(!LegacyAllowed("about:blank"));Check(!LegacyAllowed("data:text/html;base64,PHRlc3Q+"));Check(!LegacyAllowed(url));
 string section="Lados monocromáticos impressos\n"+string.Join("\n",Enumerable.Range(1,16).Select(i=>$"Mídia de teste {i}\n10"))+"\nTotal\n160";
 string html=ReportDocument.Build("Loja <teste>","Lexmark MX511de","TEST12345",section,DateTimeOffset.Parse("2026-12-04T18:51:20Z"));Check(html.Contains("Loja &lt;teste&gt;"));Check(html.Contains("15:51:20 -03:00"));Check(html.Contains("default-src 'none'"));Check(!html.Contains("<script"));Check(html.Contains("Total\n160"));if(fixturePath!=null)File.WriteAllText(fixturePath,html);return n;
 }
}
