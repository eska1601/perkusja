// Podstawia natywne MIDI, głos i schowek w miejsce funkcji przeglądarki. Reszta strony działa bez zmian.
(()=>{const N=window.PerkNative,K="__KEY__";if(!N)return;
// Oba zegary są monotoniczne; biorę pomiar o najkrótszym czasie wywołania.
let off=0,best=1e9;for(let i=0;i<30;i++){const a=performance.now(),n=N.now(K),b=performance.now();if(b-a<best){best=b-a;off=(a+b)/2-n}}
const acc={inputs:new Map(),outputs:new Map(),onstatechange:null};
function set(d){acc.inputs.clear();acc.outputs.clear();if(!d)return;const name=d.slice(2);
  acc.inputs.set("p",{id:"p",name,manufacturer:"",type:"input",state:"connected",connection:"open",onmidimessage:null});
  if(d[0]==="1")acc.outputs.set("p",{id:"p",name,type:"output",state:"connected",send(m,t){N.send(K,Array.from(m).join(","),t?t-off:0)}})}
window.__ports=d=>{set(d);acc.onstatechange&&acc.onstatechange({})};
window.__midi=(t,s,a,b)=>{const i=acc.inputs.get("p");i&&i.onmidimessage&&i.onmidimessage({data:[s,a,b],timeStamp:t+off})};
Object.defineProperty(navigator,"requestMIDIAccess",{value:async()=>{set(N.ports(K));return acc}});
const q=navigator.permissions&&navigator.permissions.query.bind(navigator.permissions);
if(q)navigator.permissions.query=d=>d&&d.name==="midi"?Promise.resolve({state:"granted"}):q(d);
window.SpeechSynthesisUtterance=function(t){this.text=t};
Object.defineProperty(window,"speechSynthesis",{value:{cancel(){N.hush(K)},speak(u){N.say(K,u.text)}}});
Object.defineProperty(navigator,"clipboard",{value:{writeText:async t=>N.copy(K,t)}});
window.__audio=()=>N.audioState(K);window.__bt=()=>N.wireless(K);
let perm=null;window.__perm=ok=>{perm&&perm(ok);perm=null};
window.__rec={
  async start(sec){if(!N.micAllowed(K)&&!await new Promise(ok=>{perm=ok;N.micAsk(K)}))return"zgoda";return N.recStart(K,sec)?"":"mikrofon"},
  seconds:()=>N.recSeconds(K),stop:()=>N.recStop(K),clear:()=>N.recClear(K),t0:()=>N.recStartMs(K)+off,
  part(i){const b=N.recPart(K,i);if(!b)return null;const s=atob(b),a=new Float32Array(s.length>>1);for(let j=0;j<a.length;j++){let v=s.charCodeAt(2*j)|s.charCodeAt(2*j+1)<<8;if(v>32767)v-=65536;a[j]=v/32768}return a},
  take(){const t=this.t0(),parts=[];let n=0;for(let i=0,a;a=this.part(i);i++){parts.push(a);n+=a.length}this.clear();const x=new Float32Array(n);let p=0;for(const a of parts){x.set(a,p);p+=a.length}return{x,t,sr:48000}}};
// Przycisk Wstecz: zamknij grę, potem piosenkę, potem apkę.
window.__back=()=>{for(const [s,b] of [["play","quit"],["res","home2"],["song","songBack"]]){const e=document.getElementById(s);if(e&&e.classList.contains("on")){document.getElementById(b).click();return true}}
  if(!document.getElementById("home")){history.back();return true}return false};
})();
