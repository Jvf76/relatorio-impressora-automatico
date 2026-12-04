// Only the specifically approved Lexmark section is accepted. Missing != zero.
(function(root){
 function parse(text){
  const lines=text.split(/\r?\n|\t+/).map(x=>x.replace(/\u00a0/g,' ').trim()).filter(Boolean);
  const normalize=s=>s.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase().replace(/\s+/g,' ');
  const begins=lines.map((s,i)=>normalize(s)==='lados monocromaticos impressos'?i:-1).filter(i=>i>=0);
  if(begins.length!==1)throw Error('COUNTER_SECTION_MISSING_OR_AMBIGUOUS');
  const begin=begins[0],stop=lines.findIndex((s,i)=>i>begin&&normalize(s)==='total');
  if(stop<0||stop-begin>200)throw Error('COUNTER_TOTAL_MISSING');
  const cells=lines.slice(begin+1,stop);
  if(cells.length<2||cells.length%2!==0||cells.some((s,i)=>i%2===1&&!/^\d{1,15}$/.test(s)))throw Error("COUNTER_ROWS_INVALID");
  const raw=lines[stop+1];if(!raw||!/^\d{1,15}$/.test(raw))throw Error('COUNTER_FORMAT_INVALID');
  const counter=Number(raw);if(!Number.isSafeInteger(counter))throw Error('COUNTER_RANGE_INVALID');
  const modelAt=lines.findLastIndex(s=>normalize(s)==='nome do modelo');
  const serialAt=lines.findLastIndex(s=>normalize(s)==='numero de serie');
  const model=lines[modelAt+1],serial=lines[serialAt+1];
  if(modelAt<0||serialAt<0||!/^Lexmark MX511de$/i.test(model)||!/^\w{5,100}$/.test(serial))throw Error('PRINTER_IDENTITY_MISSING');
  return {counter,model,serial,field:'lexmark.monochrome.media.total',section:lines.slice(begin,stop+2).join('\n')};
 }
 root.PrinterExtract={parse};
})(globalThis);
