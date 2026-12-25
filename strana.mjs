// Provede v běžící mapě kousek kódu a vypíše výsledek: node strana.mjs 'document.title'. Slovo „spustit“ spustí trasu, „ukoncit“ ji ukončí.
import { execSync } from "node:child_process";
const sh = c => execSync(c).toString(), CO = { spustit: `document.body.classList.contains("bezi")||document.getElementById("hotovo").click(),document.body.classList.contains("bezi")`, ukoncit: `document.getElementById("bUkoncit").click(),!document.body.classList.contains("bezi")` };
for (let i = 0; i < 12; i++) {                           // mapa se po otevření ještě chvíli načítá
  try {
    sh("adb forward tcp:9334 localabstract:webview_devtools_remote_" + sh("adb shell pidof cz.brno.navigace").trim());
    const t = (await (await fetch("http://127.0.0.1:9334/json")).json()).find(x => x.url.includes("/navigace/"));
    const w = new WebSocket(t.webSocketDebuggerUrl); await new Promise((r, x) => { w.onopen = r; w.onerror = x; });
    const o = new Promise(r => { w.onmessage = e => r(JSON.parse(e.data).result); });
    w.send(JSON.stringify({ id: 1, method: "Runtime.evaluate", params: { expression: `if(!window.__trasa)throw 0;` + (CO[process.argv[2]] || process.argv[2]), returnByValue: true } }));
    const v = await o; w.close();
    if (!v.exceptionDetails) { console.log(process.argv[2].slice(0, 40) + " ->", v.result.value); process.exit(CO[process.argv[2]] && !v.result.value ? 1 : 0); }
  } catch (e) { /* ještě neběží */ }
  await new Promise(r => setTimeout(r, 2000));
}
console.log("mapa neodpovídá"); process.exit(1);
