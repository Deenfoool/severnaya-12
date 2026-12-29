// Merge readings once per save. Keep handwritten corrections and already-sent sheets.
window.receiveField=rows=>{
 if(!ready){setTimeout(()=>window.receiveField(rows),100);return}
 state.pads44??=[empty()]
 const seen=new Set(state.fieldKeys||[])
 let last=-1
 for(const r of rows){
   if(seen.has(r.key))continue
   let p=state.pads44.at(-1)
   if(p.sent||(p.values[0]&&p.values[0]!==r.date)||
      (r.field>=2&&p.values[r.field])||(p.values[13]||'').length>1690){
     p=empty();state.pads44.push(p)
   }
   p.values[0] ||= r.date
   p.values[1] ||= r.time
   if(r.field>=2)p.values[r.field]=r.number.replace('.',',')
   const line=r.time+'  '+r.label+'  '+r.text
   p.values[13]=[p.values[13],line].filter(Boolean).join('\n')
   last=state.pads44.length-1
   seen.add(r.key)
 }
 if(last>=0){
   state.current44=last;state.fieldKeys=[...seen];save()
   if(el.open&&mode==='pad'){slot=last;pad()}
 }
}

// A draft belongs to an observation period, even when readings span several pages.
let station=null, selectedPeriod=0
window.stationDispatch=info=>{
 if(!ready)return
 const old=station
 station=info
 for(const p of info.periods){
  if(!p.receipt||state.log.some(row=>row.receipt===p.slot))continue
  state.log.unshift({kind:'Сводка',receipt:p.slot,time:p.stamp,text:p.summary+' • '+p.receipt})
  state.mail.unshift({from:'Диспетчер',body:p.stamp+' • Сводка принята. '+p.receipt})
  save();redraw('journal');redraw('mail');notify('Сводка принята')
 }
 if(el.open&&mode==='dispatch'){
  const p=info.periods[selectedPeriod]
  if(!old||old.periods[selectedPeriod].slot!==p.slot||old.url!==info.url||
     JSON.stringify(old.periods[selectedPeriod])!==JSON.stringify(p)||old.current!==info.current)
   reportForm(Math.min(selectedPeriod,info.current))
  else reportStatus()
 }else if(info.message&&info.message!==old?.message)notify(info.message)
}
function reportStatus(){
 const status=get('.dispatchStatus')
 if(!status||!station)return
 let p=station.periods[selectedPeriod]
 status.textContent=(station.online?'Связь есть':'Нет связи')+'   /   Репутация '+station.reputation+'   /   '+p.status
 get('.dispatchNote').textContent=station.message||'Обязательны температура, давление и скорость ветра.'
}
function reportForm(index){
 mode='dispatch'
 const body=frame('СВОДКА   /   СЕВЕРНАЯ-12')
 if(!station){node(body,'p','Ожидание связи с терминалом…');return}
 selectedPeriod=index
 const p=station.periods[index]
 const bar=node(body,'div',null,'rbar')
 station.periods.forEach((v,i)=>btn(bar,v.label+' до '+['12:00','18:00','22:10'][i],()=>reportForm(i),i===index||i>station.current))
 node(body,'div','','dispatchStatus rbar')
 node(body,'div','','dispatchNote rbar')
 reportStatus()
 const area=node(body,'div',null,'scroll'),form=node(area,'div',null,'rform compare')
 const locked=!!p.receipt||station.pending===p.slot
 const draft=((state.meteoDrafts??={})[p.slot]??=['','','','',''])
 node(form,'b',p.stamp);node(form,'b','Планшет');node(form,'b',locked?'Передано':'Бланк передачи')
 const inputs=[]
 ;[2,3,5,4,6].forEach((n,i)=>{
  node(form,'label',fields[n]+(i<3?' *':''))
  node(form,'span',p.values[i].replace('.',',')||'—')
  let cell=node(form,'div',null,'pencell')
  let a=node(cell,'input');a.maxLength=12;a.value=locked?p.submitted[i]:draft[i]
  a.disabled=locked;inputs.push(a)
  a.oninput=()=>{draft[i]=a.value;write()}
 })
 const actions=node(body,'div',null,'rbar')
 btn(actions,'К планшету',()=>pad())
 if(locked)return
 btn(actions,'Перенести замеры',()=>{
  inputs.forEach((a,i)=>a.value=draft[i]=p.values[i].replace('.',','))
  write()
 })
 const send=btn(actions,station.online?'Передать':'В очередь',async()=>{
  const values=inputs.map(a=>a.value.trim().replace(',','.').replace('−','-'))
  const bad=values.findIndex((v,i)=>!v?i<3:!/^[-+]?(?:\d+\.?\d*|\.\d+)$/.test(v))
  if(bad>=0){get('.dispatchNote').textContent='Проверьте выделенную графу';inputs[bad].focus();return}
  if(!write())return
  send.disabled=true
  try{
   if(!station.url)throw Error()
   const r=await fetch(station.url,{method:'POST',body:JSON.stringify([String(index),p.stamp,...values]),
    credentials:'omit',referrerPolicy:'no-referrer',signal:AbortSignal.timeout(4000)})
   if(!r.ok)throw Error()
   if(send.isConnected)get('.signal').textContent='Передано на проверку'
  }catch{
   if(send.isConnected)get('.signal').textContent='Сбой терминала • рация 01'
  }finally{send.disabled=false}
 },station.pending>=0)
}
