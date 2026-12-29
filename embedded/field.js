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
