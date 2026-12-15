/* Android-only adapter. Requests and document permissions belong to the native host. */
(() => {
  'use strict';
  const bridge=window.BRArenaLocal, pending=new Map(), filePending=new Map();
  const assetFetch=window.fetch.bind(window);
  let seq=0,linkEpoch=0;
  window.brAndroidLinkReset=()=>{
    linkEpoch++;
    for(const job of [...pending.values()])job.cancel();
  };
  window.brAndroidReply=(id,status,body,headers={})=>{
    const job=pending.get(id); if(!job)return;
    job.finish();
    if(!status){job.reject(new Error('Lamp unavailable'));return;}
    try{const bytes=Uint8Array.from(atob(body),c=>c.charCodeAt(0));
      job.resolve(new Response(status===204||status===304?null:bytes,{status,headers}));
    }catch(error){job.reject(error);}
  };
  window.fetch=async (path,opts={})=>{
    if(typeof path!=='string')throw new Error('Blocked request');
    // Examples/specification are local bundled assets, never arbitrary URLs.
    if(/^\/arena\/scenarios\/(?:examples\/)?[A-Za-z0-9_.-]+\.(?:json|md)$/.test(path)&&!path.includes('..')&&(!opts.method||opts.method==='GET')&&!opts.body)
      return assetFetch(path,opts);
    const scenario=path.startsWith('/arena/scenarios/api/v1/');
    const original=path.startsWith('/arena/og/api/');
    if(!scenario&&!original&&!path.startsWith('/arena/api/v2/'))throw new Error('Blocked request');
    const epoch=linkEpoch;
    let body=opts.body??'';
    const headers=new Headers(opts.headers);
    if(scenario||original){
      if(body instanceof Blob)body=await body.arrayBuffer();
      if(typeof body==='string')body=new TextEncoder().encode(body);
      if(body instanceof ArrayBuffer)body=new Uint8Array(body);
      if(!ArrayBuffer.isView(body)||body.byteLength>(original?(path.startsWith('/arena/og/api/game?')?40960:12288):8192))throw new Error('Request is too large');
      body=new Uint8Array(body.buffer,body.byteOffset,body.byteLength);
      let raw='';for(let i=0;i<body.length;i+=4096)raw+=String.fromCharCode(...body.subarray(i,i+4096));
      body=btoa(raw);
    }else if(typeof body!=='string')throw new Error('Blocked request');
    return new Promise((resolve,reject)=>{
    const id=++seq;
    const signal=opts.signal;
    if(epoch!==linkEpoch||signal?.aborted){reject(new DOMException('Request aborted','AbortError'));return;}
    const finish=()=>{pending.delete(id);clearTimeout(timer);signal?.removeEventListener('abort',cancel);};
    const cancelNative=()=>{try{bridge.cancelRequest?.(id);}catch{}};
    const cancel=()=>{cancelNative();finish();reject(new DOMException('Request aborted','AbortError'));};
    const timer=setTimeout(()=>{cancelNative();finish();reject(new Error('Lamp timeout'));},scenario||original?12000:8000);
    signal?.addEventListener('abort',cancel,{once:true});
    pending.set(id,{resolve,reject,finish,cancel});
    try{
      if(scenario||original)bridge.requestBytes(id,opts.method||'GET',path,headers.get('X-BR-Token')||'',headers.get('Content-Type')||'application/octet-stream',body);
      else bridge.request(id,opts.method||'GET',path,headers.get('X-BR-Token')||'',body);
    }
    catch(err){finish();reject(err);}
    });
  };
  window.brAndroidFileReply=(id,status,encoded)=>{
    const job=filePending.get(id);if(!job)return;filePending.delete(id);
    if(!status){job.reject(new DOMException('Document selection cancelled','AbortError'));return;}
    try{const text=new TextDecoder('utf-8',{fatal:true}).decode(Uint8Array.from(atob(encoded),c=>c.charCodeAt(0)));
      if(status!==200){job.reject(new Error(text||'Document unavailable'));return;}
      job.resolve(job.open?JSON.parse(text):undefined);
    }catch(error){job.reject(error);}
  };
  const documentCall=(open,args=[])=>new Promise((resolve,reject)=>{
    const id=++seq;filePending.set(id,{open,resolve,reject});
    try{if(open)bridge.openDocument(id);else bridge.saveDocument(id,...args);}
    catch(error){filePending.delete(id);reject(error);}
  });
  window.brAndroidFiles={open:()=>documentCall(true),save:(name,mime,text)=>documentCall(false,[name,mime,text])};
  document.addEventListener('click',e=>{
    if(!e.target.closest('button#screen'))return;
    e.preventDefault();e.stopImmediatePropagation();bridge.showPublic();
  },true);
})();
