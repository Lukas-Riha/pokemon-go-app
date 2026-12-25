// Nahlédne do mapy v běžící aplikaci a ověří, že se kreslí po celém plátně.
import { execSync } from "node:child_process";
const sh = c => execSync(c).toString();
const s = "webview_devtools_remote_" + sh("adb shell pidof cz.brno.navigace").trim();   // jiné aplikace mívají vlastní
sh("adb forward tcp:9333 localabstract:" + s);
const t = (await (await fetch("http://127.0.0.1:9333/json")).json()).find(x => x.url.includes("/navigace/"));
const w = new WebSocket(t.webSocketDebuggerUrl); await new Promise(r => w.onopen = r);
let n = 0; const dej = (method, params) => new Promise(r => { const id = ++n; w.addEventListener("message", e => { const d = JSON.parse(e.data); if (d.id === id) r(d.result); }); w.send(JSON.stringify({ id, method, params })); });
const js = async x => (await dej("Runtime.evaluate", { expression: x, awaitPromise: true, returnByValue: true })).result.value;
import { writeFileSync } from "node:fs";
const r = JSON.parse(await js(`(async()=>{const m=window.__mapa,c=m.getCanvas(),g=c.getContext("webgl2");
  const obr=await new Promise(r=>{m.once("render",()=>{const x=new Uint8Array(4*9),v=[];for(let i=1;i<10;i++){const q=new Uint8Array(4);g.readPixels(c.width/2,Math.round(c.height*i/10),1,1,g.RGBA,g.UNSIGNED_BYTE,q);v.push([...q].join())}r([v,c.toDataURL("image/jpeg",.7)])});m.triggerRepaint();});
  return JSON.stringify({body:obr[0],obr:obr[1],stav:{dlazdice:m.areTilesLoaded(),vrstev:m.getStyle().layers.length}});})()`));
console.log("plátno mapy:", r.body.join(" | ")); console.log(JSON.stringify(r.stav));
writeFileSync("snimky/0-platno.jpg", Buffer.from(r.obr.split(",")[1], "base64"));
const kreseb = await js(`new Promise(r=>{let n=0;const f=()=>n++;window.__mapa.on("render",f);setTimeout(()=>{window.__mapa.off("render",f);r(n);},4000);})`);
console.log("překreslení za 4 s:", kreseb);          // stojící mapa se nesmí kreslit pořád dokola, žere to baterku
w.close();
process.exit(r.body.every(b => b.endsWith(",255")) && kreseb < 25 ? 0 : 1);
