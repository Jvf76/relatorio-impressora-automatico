using System.Net;
namespace PrinterCollector;
static class ReportDocument
{
    public static string Build(string store, string model, string serial, string section, DateTimeOffset at) =>
        "<!doctype html><html lang='pt-BR'><head><meta charset='utf-8'>"+
        "<meta http-equiv='Content-Security-Policy' content=\"default-src 'none';style-src 'unsafe-inline';base-uri 'none';form-action 'none'\">"+
        "<style>html{margin:0;padding:0}body{font:13px Arial;margin:0;width:190mm}pre{font:12px/1.35 Arial;white-space:pre-wrap;overflow-wrap:anywhere}h1{font-size:20px;margin:0 0 12px}p{margin:10px 0}</style></head><body>"+
        "<h1>Estatísticas do dispositivo</h1><p>"+WebUtility.HtmlEncode(store+" · "+model+" · Série "+serial)+
        "</p><p>Coleta: "+LocalSchedule.Brazil(at).ToString("dd/MM/yyyy HH:mm:ss zzz")+"</p><pre>"+
        WebUtility.HtmlEncode(section)+"</pre><p>Seção extraída da página web da impressora. PDF preparado pelo coletor; não é o Relatório de ativo do firmware.</p></body></html>";
}
