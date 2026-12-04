using PrinterCollector;
static class DeliveryTests
{
 public static async Task<int> Run(){int count=0;void Check(bool ok){count++;if(!ok)throw new Exception("Local delivery test "+count+" failed");}
 DateTimeOffset now=DateTimeOffset.Parse("2026-12-10T15:00:00Z");var settings=new Settings("192.168.1.2","Teste","TEST123",Enabled:true,Day:5,Hour:9);Reading Reading()=>new(Guid.NewGuid(),now,"TEST123","Lexmark MX511de",1234,"lexmark.monochrome.media.total","JVBERi0xLjQ=");
 Check(LocalSchedule.LatestDue(DateTimeOffset.Parse("2026-02-28T15:00:00Z"),31,9)=="2026-02");Check(LocalSchedule.LatestDue(DateTimeOffset.Parse("2026-02-28T10:00:00Z"),31,9)=="2026-01");Check(LocalSchedule.After("2026-12")=="2027-01");Check(LocalSchedule.Backoff(20)==60);
 var store=new MemoryStore(new Journal("2026-12"));var mail=new FakeMail();int captures=0;Task<Reading> Collect(Settings s){captures++;return Task.FromResult(Reading());}var engine=new LocalDelivery(store,mail,Collect,()=>now);
 await engine.Tick(settings with{Enabled=false});Check(captures==0&&mail.Count==0);
 await engine.Tick(settings);Check(mail.Count==1&&store.Value.NextMonth=="2027-01"&&store.Value.Pending==null);await engine.Tick(settings);Check(mail.Count==1);
 store.Value=new Journal("2026-10");await engine.Tick(settings);Check(mail.Last!.MissedFrom=="2026-10"&&mail.Last.Period=="2026-12"&&store.Value.NextMonth=="2027-01");Check(mail.Last.Reading.CollectedAt==now);
 store.Value=new Journal("2026-12");mail.Mode="before";try{await engine.Tick(settings);}catch{}Check(store.Value.Pending!.Status=="PREPARED");int sends=mail.Count;await engine.Tick(settings);Check(mail.Count==sends);now=now.AddMinutes(3);mail.Mode="ok";await engine.Tick(settings);Check(store.Value.Pending==null);
 store.Value=new Journal("2026-12");mail.Mode="after";try{await engine.Tick(settings);}catch{}Check(store.Value.Pending!.Status=="UNKNOWN");sends=mail.Count;now=now.AddHours(2);await engine.Tick(settings);Check(mail.Count==sends);engine.ResolveUnknown(true);Check(store.Value.NextMonth=="2027-01");
 var job=new PendingDelivery(Guid.NewGuid(),"2026-12","2026-12",Reading(),"SENDING");store.Value=new Journal("2026-12",job);await engine.Tick(settings);Check(store.Value.Pending!.Status=="UNKNOWN"&&mail.Count==sends);engine.ResolveUnknown(false);Check(store.Value.Pending!.Status=="PREPARED");mail.Mode="ok";await engine.Tick(settings);Check(mail.Count==sends+1);
 store.Value=new Journal("2026-12",job with{Status="PREPARED",Reading=Reading() with{CollectedAt=now.AddDays(-2)}});captures=0;await engine.Tick(settings);Check(captures==1);
 store.Value=new Journal("2026-12",LastCounter:99999);sends=mail.Count;try{await engine.Tick(settings);}catch{}Check(mail.Count==sends&&store.Value.Pending==null);
 store.Value=new Journal("2027-01");captures=0;await engine.Tick(settings);Check(captures==0);
 store.Value=new Journal("2026-10",job with{Period="2026-10",MissedFrom="2026-10",Status="PREPARED"});mail.Mode="ok";await engine.Tick(settings);Check(mail.Last!.Period=="2026-12"&&store.Value.NextMonth=="2027-01");
 // State must be persisted before transmitting; failed persistence cannot send data.
 store.Value=new Journal("2026-12");store.FailSending=true;sends=mail.Accepted;try{await engine.Tick(settings);}catch{}Check(mail.Accepted==sends);store.FailSending=false;
 return count;}
 sealed class MemoryStore(Journal initial):IJournalStore{public Journal Value=initial;public bool FailSending;public Journal Load()=>Value;public void Save(Journal j){if(FailSending&&j.Pending?.Status=="SENDING")throw new IOException();Value=j;}}
 sealed class FakeMail:IReportMail{public int Count,Accepted;public string Mode="ok";public PendingDelivery? Last;public Task Send(Settings s,PendingDelivery job,Action before){Count++;Last=job;if(Mode=="before")throw new IOException();before();if(Mode=="after")throw new IOException();Accepted++;return Task.CompletedTask;}}
}
