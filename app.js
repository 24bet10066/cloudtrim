'use strict';
const $=id=>document.getElementById(id);
const money=n=>(n/100).toLocaleString('en-US',{style:'currency',currency:'USD'});
const total=items=>items.reduce((n,r)=>n+r.cents,0);
const node=(name,text,cls='')=>{const b=document.createElement(name);b.textContent=text;b.className=cls;return b};
let inventory=[],findings=[],source,loading=0;
function report(message=''){$('error').textContent=message;$('error').hidden=!message}
function load(data,label){
  const next=parse(data);
  inventory=next;source=label;
  report();reset();
}
function reset(){
  $('decision').hidden=true;
  findings=scan(inventory);
  $('filter').value='Open';
  render();
}
async function sample(){
  const turn=++loading, name=$('dataset').value;
  if(!name)return;
  try{
    const response=await fetch(name+'.csv');
    if(!response.ok)throw Error('Sample unavailable. Retry or choose a file.');
    const text=await response.text();
    if(turn!==loading)return;
    load(text,'Sample inventory');
    if(name==='aws-startup-export'){
      const first=$('list').querySelector('details');
      if(first)first.open=true;
    }
  }catch(e){if(turn===loading)report(e.message)}
}
function render(){
  const open=findings.filter(f=>f.status==='Open');
  const spend=total(inventory), waste=total(open);
  $('spend').textContent=money(spend);$('waste').textContent=money(waste);$('annual').textContent=money(waste*12);
  $('ratio').textContent=(spend?100*waste/spend:0).toFixed(2)+'% of monthly spend';
  $('count').textContent=inventory.length+' resources';
  $('open').textContent=open.length;
  $('reviewed').textContent=(findings.length-open.length)+' of '+findings.length+' reviewed';
  $('source').textContent=source+' · '+inventory[0].provider;
  const groups=Object.keys(rules).map(code=>({code,sum:total(open.filter(f=>f.code===code))})).sort((a,b)=>b.sum-a.sum);
  $('insight').textContent=waste?'Opportunities by rule':'No open costs flagged';
  $('breakdown').replaceChildren();
  for(const g of groups){
    const item=node('div',rules[g.code][0]),meter=document.createElement('meter');
    meter.max=waste||1;meter.value=g.sum;meter.setAttribute('aria-label',rules[g.code][0]+' share of flagged cost');
    item.append(node('b',money(g.sum)),meter);$('breakdown').append(item);
  }
  $('list').replaceChildren();
  for(const f of findings.filter(visible)){
    const {r,code,cents,status}=f;
    const [label,info,severity]=rules[code],row=node('details',''),bar=node('summary','');
    bar.append(node('b',r.name),node('span',label),node('small',r.environment),node('span',status,'tag'),node('strong',money(cents)));
    const detail=node('div','','detail'),controls=node('div','','controls');
    detail.append(node('small',severity+' · '+r.region+' · '+r.external_id+' · '+money(r.cents)+'/month'));
    const evidence=code==='IDLE_VM'?r.average_cpu_percent+'% average CPU, '+r.running_days+' days running. ':'';
    const math=code==='OVERSIZED_NON_PROD_DATABASE'
      ? money(r.cents)+' × 55% = '+money(cents)+' per month'
      : money(cents)+' per month if the full charge can be avoided';
    detail.append(node('p',evidence+info),node('p',math));
    for(const [next,label] of [['Resolved','Mark resolved'],['Ignored','Ignore'],['Open','Reopen']]){
      if(status===next)continue;
      const btn=node('button',label,next==='Resolved'?'accent':'');
      btn.onclick=()=>{
        f.status=next;
        render();
        const remaining=total(findings.filter(item=>item.status==='Open'));
        const decision=$('decision');
        decision.textContent=r.name+' · '+next+'. Open estimate '+money(waste)+' → '+money(remaining)+'. This review does not change the cloud bill.';
        decision.hidden=false;
      };
      controls.append(btn);
    }
    detail.append(controls);row.append(bar,detail);$('list').append(row);
  }
  $('export').disabled=!$('list').children.length;
  if($('export').disabled)$('list').append(node('p','No findings in this view.'));
}
function visible(f){return $('filter').value==='All'||$('filter').value===f.status}
$('dataset').onchange=sample;
$('reset').onclick=()=>{if(inventory.length){report();reset()}};
$('filter').onchange=()=>{if(inventory.length)render()};
$('import').onclick=()=>$('file').click();
$('file').onchange=async()=>{
  const f=$('file').files[0];$('file').value='';if(!f)return;
  const turn=++loading;
  try{
    if(f.size>1048576)throw Error('Choose a CSV under 1 MiB.');
    const data=await f.text();
    if(turn!==loading)return;
    load(data,'Imported inventory');
    if(!$('custom')){
      const opt=node('option','Local CSV');opt.id='custom';opt.value='';opt.disabled=true;$('dataset').append(opt);
    }
    $('dataset').value='';
  }catch(e){if(turn===loading)report('Import failed. '+e.message)}
};
$('export').onclick=()=>{
  const data=[['resource','environment','rule','status','estimated_monthly_usd'],...findings.filter(visible).map(f=>[f.r.name,f.r.environment,f.code,f.status,(f.cents/100).toFixed(2)])];
  const link=document.createElement('a');
  link.download='cloudtrim-findings.csv';link.href=URL.createObjectURL(new Blob([csv(data)],{type:'text/csv;charset=utf-8'}));
  link.click();setTimeout(()=>URL.revokeObjectURL(link.href),1500);
};
const requested=new URLSearchParams(location.search).get('sample');
if(requested==='aws')$('dataset').value='aws-startup-export';
if(requested==='azure')$('dataset').value='azure-nonprod-export';
sample();
