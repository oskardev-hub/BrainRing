/* Android-only shim. It never loads files or sends network traffic itself. */
(() => {
  'use strict';
  const bridge=window.BRArenaLocal, pending=new Map();
  let seq=0;
  window.brAndroidReply=(id,status,body)=>{
    const job=pending.get(id); if(!job)return;
    pending.delete(id);clearTimeout(job.timer);
    if(!status){job.reject(new Error('Lamp unavailable'));return;}
    const bytes=Uint8Array.from(atob(body),c=>c.charCodeAt(0));
    job.resolve(new Response(status===204||status===304?null:bytes,{status}));
  };
  window.fetch=(path,opts={})=>new Promise((resolve,reject)=>{
    const id=++seq;
    if(typeof path!=='string'||!path.startsWith('/arena/api/v2/')||typeof (opts.body??'')!=='string'){reject(new Error('Blocked request'));return;}
    const timer=setTimeout(()=>{pending.delete(id);reject(new Error('Lamp timeout'));},8000);
    pending.set(id,{resolve,reject,timer});
    try{bridge.request(id,opts.method||'GET',path,new Headers(opts.headers).get('X-BR-Token')||'',opts.body??'');}
    catch(err){clearTimeout(timer);pending.delete(id);reject(err);}
  });
  document.addEventListener('click',e=>{
    if(!e.target.closest('#screen'))return;
    e.preventDefault();e.stopImmediatePropagation();bridge.showPublic();
  },true);
})();
