using System.Net;using System.Text.Json;using PrinterCollector;
// Test-only protected-store substitute. It does NOT validate Windows DPAPI.
namespace PrinterCollector {
 static class State {
  public static string Version=>"test";
  public static readonly string Root=Path.Combine(Path.GetTempPath(),"uai-central-tests-"+Guid.NewGuid());
  public static void Save<T>(string p,T value){Directory.CreateDirectory(Root);File.WriteAllText(p,JsonSerializer.Serialize(value));}
  public static T Load<T>(string p)=>JsonSerializer.Deserialize<T>(File.ReadAllText(p))!;
  public static void Log(string s){}
 }
}
static class CentralTests {
 sealed class Transport:HttpMessageHandler {
  public string? ErrorCode; public bool LoseResponse=true,Unavailable;public int Activations,Results,Captures;public Guid TaskId=Guid.NewGuid(),CollectorId=Guid.NewGuid();
  protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage req,CancellationToken token){
   if(ErrorCode!=null)return new HttpResponseMessage(HttpStatusCode.BadRequest){Content=new StringContent(JsonSerializer.Serialize(new{code=ErrorCode}),System.Text.Encoding.UTF8,"application/json")};
   if(Unavailable)throw new HttpRequestException("simulated TLS/network failure");
   string path=req.RequestUri!.AbsolutePath;object body;
   if(path.EndsWith("activate")){Activations++;body=new{id=CollectorId};}
   else {
    if(req.Headers.Authorization?.Scheme!="Bearer")throw new Exception("Missing authentication");
    if(path.EndsWith("heartbeat"))body=new{store="Synthetic",model="Lexmark MX511de",serial="TEST"};
    else if(path.EndsWith("claim"))body=Results>0?new{}:new{id=TaskId,deadline=DateTimeOffset.UtcNow.AddMinutes(5),model="Lexmark MX511de",serial="TEST"};
    else {Results++;var data=await req.Content!.ReadAsStringAsync(token);if(!data.Contains("pdfBase64"))throw new Exception("Contract casing");if(LoseResponse){LoseResponse=false;throw new HttpRequestException("lost response");}body=new{accepted=true};}
   }
   return new HttpResponseMessage(HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(body),System.Text.Encoding.UTF8,"application/json")};
  }
 }
 public static async Task Run(){
  try {
   Central.Prepare("192.168.30.200",new string('a',43));var before=State.Load<CentralConfig>(Central.ConfigPath);
   var transport=new Transport();using var c=new Central(transport);
   Task<Reading> Capture(Settings s){transport.Captures++;return Task.FromResult(new Reading(Guid.NewGuid(),DateTimeOffset.UtcNow,"TEST","Lexmark MX511de",123,"lexmark.monochrome.media.total","JVBERi10ZXN0"));}
   try{await c.Tick(Capture,_=>{});throw new Exception("Expected lost response");}catch(HttpRequestException){}
   var active=State.Load<CentralConfig>(Central.ConfigPath);
   if(active.Token!=null||active.Secret!=before.Secret||active.CollectorId!=transport.CollectorId)throw new Exception("Activation persistence");
   try { Central.ReplacePendingToken("192.168.30.200",new string('b',43)); throw new Exception("Active identity must not change"); }
   catch(CaptureFailure e) { if(e.Code!="ALREADY_ACTIVATED")throw; }
   if(State.Load<CentralConfig>(Central.ConfigPath)!=active)throw new Exception("Relink changed credential");
   await c.Tick(Capture,_=>{});
   if(transport.Captures!=1||transport.Results!=2||transport.Activations!=1)throw new Exception("Must retry same report without recapture or reactivation");
   Central.ChangePrinter("192.168.30.201");
   var changed=State.Load<CentralConfig>(Central.ConfigPath);
   if(changed.Printer!="192.168.30.201" || changed with {Printer=active.Printer} != active)throw new Exception("IP edit changed identity");
   foreach(var invalid in new[]{"8.8.8.8","http://192.168.30.200","bad","127.0.0.1"}) {
    try{Central.ChangePrinter(invalid);throw new Exception("Invalid IP accepted");}catch(CaptureFailure){}
   }
   Central.ChangePrinter(active.Printer);
   transport.Unavailable=true;try{await c.Tick(Capture,_=>{});throw new Exception("Expected unavailable");}catch(HttpRequestException){}
   if(State.Load<CentralConfig>(Central.ConfigPath)!=active)throw new Exception("Offline must preserve credential");
   foreach(string code in new[]{"ACTIVATION_INVALID","ACTIVATION_EXPIRED","ACTIVATION_USED","ACTIVATION_REVOKED","RATE_LIMIT"}) {
    File.Delete(Central.ConfigPath);
    string privateToken=new string('x',43);Central.Prepare("192.168.30.200",privateToken);
    var original=State.Load<CentralConfig>(Central.ConfigPath);
    using var rejected=new Central(new Transport{ErrorCode=code});
    try{await rejected.Tick(Capture,_=>{});throw new Exception("Expected rejection");}
    catch(CaptureFailure e){if(e.Code!=code||e.Message.Contains(privateToken)||e.Message.Contains(original.Secret))throw new Exception("Unsafe or incorrect error");}
    if(State.Load<CentralConfig>(Central.ConfigPath)!=original)throw new Exception("Rejection lost recovery data");
   }
   Console.WriteLine("Central collector activation, authenticated upload, lost-response retry and offline persistence checks passed (mock transport/store; not Windows DPAPI).");
  }finally{if(Directory.Exists(State.Root))Directory.Delete(State.Root,true);}
 }
}
