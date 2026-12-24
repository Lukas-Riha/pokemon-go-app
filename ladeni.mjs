// Nahlédne do mapy v běžící aplikaci: co je načtené a jestli se opravdu kreslí.
import { execSync } from "node:child_process";
const sh = c => execSync(c).toString();
const s = sh("adb shell cat /proc/net/unix").match(/webview_devtools_remote_\d+/)[0];
sh("adb forward tcp:9333 localabstract:" + s);
const t = (await (await fetch("http://127.0.0.1:9333/json")).json()).find(x => x.url.includes("navigace-3d"));
const w = new WebSocket(t.webSocketDebuggerUrl); await new Promise(r => w.onopen = r);
let n = 0; const dej = (method, params) => new Promise(r => { const id = ++n; w.addEventListener("message", e => { const d = JSON.parse(e.data); if (d.id === id) r(d.result); }); w.send(JSON.stringify({ id, method, params })); });
const js = async x => (await dej("Runtime.evaluate", { expression: x, awaitPromise: true, returnByValue: true })).result.value;
for (let i = 0; i < 6; i++) {
  console.log(await js(`(async()=>{const m=window.__mapa;let k=0;const f=()=>k++;m.on("render",f);const t0=performance.now();m.triggerRepaint();await new Promise(r=>setTimeout(r,3000));m.off("render",f);
    const c=m.getCanvas(),g=c.getContext("webgl2");return JSON.stringify({ua:navigator.userAgent.match(/Chrome.[0-9]+/)[0],gpu:g.getParameter(g.VERSION),chyba:g.getError(),ztraceny:g.isContextLost(),styl:m.isStyleLoaded(),dlazdice:m.areTilesLoaded(),vrstev:m.getStyle().layers.length,kreslil:k,
      platno:[c.width,c.height,c.clientWidth,c.clientHeight],stred:m.getCenter(),zoom:m.getZoom(),sklon:m.getPitch(),tri:window.__tri(),stroje:document.visibilityState})})()`));
}
w.close();
