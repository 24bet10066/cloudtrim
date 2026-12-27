'use strict';
const rules = {
  OVERSIZED_NON_PROD_DATABASE:['High-tier database','High-tier dev or staging database running 24/7. Check peak load before resizing. Estimate uses 55% of monthly cost.','MEDIUM'],
  IDLE_VM:['Idle VM','CPU below 5% for a running VM with at least 7 days of uptime. Check standby requirements and peaks before scheduling downtime.','HIGH'],
  UNATTACHED_VOLUME:['Unattached volume','No active attachment. Confirm retention rules, backup status and ownership before removing storage.','MEDIUM'],
  UNUSED_PUBLIC_IP:['Idle public IP','Allocated with no active use. Check DNS and allowlists before releasing this address.','LOW']
};
function rows(text) {
  let table=[], row=[], cell='', quote=false, closed=false;
  text=text.replace(/^\uFEFF/,'').replace(/\r\n?/g,'\n')+'\n';
  for(let i=0;i<text.length;i++){
    const c=text[i];
    if(quote){
      if(c!=='"')cell+=c;
      else if(text[i+1]==='"'){cell+='"';i++}
      else{quote=false;closed=true}
    }else if(c===','||c==='\n'){
      row.push(cell.trim());cell='';closed=false;
      if(row.length>14)throw Error('Maximum 14 columns. Use the CSV template.');
      if(c==='\n'){
        if(row.length>1||row[0]) table.push(row);
        if(table.length>1001)throw Error('Maximum 1,000 resources.');
        row=[];
      }
    }else if(!closed&&c==='"'&&!cell.trim()){quote=true;cell=''}
    else if((closed && !/\s/.test(c))||c==='"')throw Error('Check quotation marks in the CSV.');
    else cell+=c;
  }
  if(quote)throw Error('Unclosed CSV field.');
  return table;
}
function parse(text){
  const required='provider resource_type external_id name region environment status monthly_cost_usd'.split(' ');
  const allowed=required.concat('average_cpu_percent running_days size_gb tier running24x7 attachment_status'.split(' '));
  const [keys,...data]=rows(text);
  if(!keys||new Set(keys).size!==keys.length||keys.some(k=>!allowed.includes(k))||required.some(k=>!keys.includes(k)))throw Error('Use the sample CSV headers, with no extra or duplicate columns.');
  if(!data.length)throw Error('Add at least one resource.');
  const ids=new Set();let provider;
  return data.map((line,i)=>{
    function check(b,s){if(!b)throw Error('Row '+(i+2)+' • '+s)}
    check(keys.length===line.length,'Column count does not match the header.');
    const r=Object.fromEntries(keys.map((k,j)=>[k,line[j]]));
    for(const k of required)check(r[k],k+' is required.');
    for(const k of ['provider','resource_type','status']) r[k]=r[k].toUpperCase();
    for(const [k,max] of Object.entries({name:255,external_id:255,status:32,region:100,environment:64}))check(r[k].length<=max,k+' is too long.');
    check(['AWS','AZURE'].includes(r.provider)&&(!provider||r.provider===provider),'Use one provider per file, AWS or Azure.');
    provider=r.provider;
    check(['VM','PUBLIC_IP','STORAGE_VOLUME','DATABASE'].includes(r.resource_type),'Unknown resource type.');
    check(/^[\w.:/-]+$/.test(r.external_id)&&/^[\w-]+$/.test(r.region)&&!r.region.includes('_'),'Check the ID or region.');
    check(!ids.has(r.external_id),'Duplicate resource ID.');ids.add(r.external_id);
    const cost=r.monthly_cost_usd;
    check(/^\d+(\.\d+)?$/.test(cost),'Enter a positive or zero USD amount.');
    const [whole,fraction='']=cost.split('.');
    r.cents=Number(whole)*100+Number((fraction+'00').slice(0,2))+(Number(fraction[2])>=5?1:0);
    check(r.cents<1e12,'Monthly cost is too large.');
    if(r.average_cpu_percent)check(/^\d+(\.\d+)?$/.test(r.average_cpu_percent)&&Number(r.average_cpu_percent)<=100,'CPU must be between 0 and 100.');
    for(const k of ['running_days','size_gb'])if(r[k])check(/^\d+$/.test(r[k])&&Number(r[k])<=2147483647,'Invalid '+k+'.');
    if(r.running24x7)check(/^(true|false)$/i.test(r.running24x7),'Use true or false for running24x7.');
    return r;
  });
}
function scan(inventory){
  const results=[];
  for(const r of inventory){
    const t=r.resource_type; let code;
    if(t==='VM'&&r.status==='RUNNING'&&r.average_cpu_percent&&+r.average_cpu_percent<5&&+r.running_days>=7)code='IDLE_VM';
    if(t==='STORAGE_VOLUME'&&r.status==='UNATTACHED')code='UNATTACHED_VOLUME';
    if(t==='PUBLIC_IP'&&r.status==='ALLOCATED_IDLE')code='UNUSED_PUBLIC_IP';
    if(t==='DATABASE'&&/^(staging|dev)$/i.test(r.environment)&&/^high$/i.test(r.tier)&&/^true$/i.test(r.running24x7))code='OVERSIZED_NON_PROD_DATABASE';
    if(code)results.push({r,code,cents:t==='DATABASE'?Math.round(r.cents*55/100):r.cents,status:'Open'});
  }
  return results.sort((a,b)=>b.cents-a.cents);
}
function csv(data){
  return data.map(row=>row.map(raw=>{
    const s=String(raw).replace(/[\u0000-\u001f]/g,' ');
    return '"'+(/^\s*[=+\-@]/.test(s)?"'":"")+s.replace(/"/g,'""')+'"';
  }).join(',')).join('\r\n');
}
if(typeof module!=='undefined')module.exports={parse,scan,rules,csv};
