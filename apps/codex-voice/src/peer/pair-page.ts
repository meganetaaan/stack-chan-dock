export function peerPhase(current: string, event: unknown): string {
  if (event === 'Hub registered webrtc.ptt.v1') return 'online'
  if (event === 'Hub disconnected') return 'connecting'
  if ((current === 'online' || current === 'standby') && event === 'PTT ready') return 'ready'
  if (current === 'ready' && event === 'PTT standby') return 'standby'
  if ((current === 'ready' || current === 'standby') &&
      (event === 'Hub session ended' || event === 'peer closed' || event === 'peer failed')) {
    return 'online'
  }
  return current
}

export function pairingPage(nonce: string) {
  return `<!doctype html>
<html lang="ja"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>PC Dock | Stack-chan</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#f3f5f8;color:#162238;font:16px/1.65 system-ui,"Yu Gothic UI",sans-serif}
main{width:min(460px,94%);margin:clamp(24px,11vh,104px) auto}
header{display:flex;align-items:center;gap:12px;font-weight:700;margin:0 0 20px 4px}
svg{background:#1955b5;border-radius:12px}
section{padding:clamp(20px,5vw,34px);border:1px solid #dae0ea;border-radius:20px;background:white;box-shadow:0 8px 26px #23385b09}
h1{font-size:24px;line-height:1.35;margin:0 0 12px;overflow-wrap:anywhere}
p{font-size:14px;margin:10px 0;color:#4b5970}
#origin{font:14px/1.6 monospace;overflow-wrap:anywhere}
label{display:block;font-weight:600;margin:22px 0 6px}
input,button{font:inherit;width:100%;border-radius:9px;min-height:48px}
input{padding:12px;border:1px solid #8594ab;font:20px monospace;text-transform:uppercase;letter-spacing:.06em}
input::placeholder{color:#69748a}
button{background:#1955b5;color:white;font-weight:600;cursor:pointer;border:none;margin-top:16px}
button:hover{background:#134491}
button:disabled{opacity:.7;cursor:wait}
:focus-visible{outline:3px solid #2976ed;outline-offset:3px}
.secondary{background:white;color:#194a96;border:1px solid #b8c4d6}
.secondary:hover{background:#edf3fc}
#error,#offline{color:#aa2631}
:empty{margin:0}
#badge{display:inline-block;font-size:14px;font-weight:600;border-radius:6px;padding:4px 10px;background:#edf3fc;color:#194a96}
#badge[data-phase=online],#badge[data-phase=ready]{background:#dff7ec;color:#116444}
</style>
<main>
<header><svg width="40" height="40" viewBox="0 0 40 40" aria-hidden="true"><rect x="6" y="10" width="28" height="21" rx="6" fill="none" stroke="white" stroke-width="2"/><path d="M14 18v3m12-3v3m-8 4h4" stroke="white" stroke-width="3" stroke-linecap="round"/></svg>Stack-chan PC Dock</header>
<section>
<div aria-live="polite"><h1 id="title">接続を確認中…</h1>
<p id="origin"></p>
<div id="details" hidden><span id="badge"></span><p id="hint"></p></div></div>
<p id="offline" role="alert"></p>
<button id="change" class="secondary" hidden>再ペアリング</button>
<form hidden>
<label for="code">ペアリングコード</label>
<p id="help">Hub の「ランタイム」で発行したコードを入力してください。</p>
<input id="code" aria-describedby="help error" autocomplete="off" spellcheck="false" required placeholder="ABCD-1234-EF56" maxlength="24">
<p id="error" role="alert"></p>
<button id="submit">ペアリングする</button>
<button id="cancel" type="button" class="secondary" hidden>キャンセル</button>
</form>
</section></main>
<script nonce="${nonce}">
const el=id=>document.getElementById(id)
const form=document.querySelector('form')
const headers={'X-Dock':'${nonce}'}
const states={
  online:['オンライン','端末の接続を待っています。'],
  ready:['会話可能','端末の「Hold to talk」を長押しして話してください。'],
  standby:['会話停止中','端末で会話を再開してください。'],
  waiting:['割り当て待ち','Hub の「ランタイム」で端末とエージェントを割り当ててください。'],
  retrying:['再接続中','Hub との通信を確認してください。自動で再接続します。'],
  connecting:['接続中','Hub への接続を待っています。'],
  revoked:['登録が無効です','新しいコードでペアリングしてください。']
}
let editing=false,last='',current,request=0
function render(state){
  const {phase,name,origin}=state
  current=state
  const show=editing||phase==='new'||phase==='revoked'
  const key=JSON.stringify([state,editing])
  if(key===last)return
  last=key
  el('title').textContent=show?'Hub とペアリング':name||'PC Dock'
  el('origin').textContent=origin
  el('details').hidden=show&&phase!=='revoked'
  if(states[phase]){
    el('badge').dataset.phase=phase
    el('badge').textContent=states[phase][0]
    el('hint').textContent=states[phase][1]
  }
  form.hidden=!show
  el('change').hidden=show
  el('cancel').hidden=!editing
  el('help').textContent=editing?'新しいコードでペアリングすると現在の接続が切れます。':'Hub の「ランタイム」で発行したコードを入力してください。'
}
async function refresh(){
  const seq=++request
  try{
    const res=await fetch('/status',{headers})
    if(!res.ok)throw Error()
    const state=await res.json()
    if(seq!==request)return
    el('offline').textContent=''
    render(state)
  }catch{
    if(seq!==request)return
    el('offline').textContent='PC Dock に接続できません。起動状態を確認し、ページを再読み込みしてください。'
  }
}
function clearForm(){
  form.reset()
  el('error').textContent=''
  editing=false
}
el('change').onclick=()=>{editing=true;render(current);el('code').focus()}
el('cancel').onclick=()=>{clearForm();render(current);el('change').focus()}
form.onsubmit=async e=>{
  e.preventDefault()
  const input=el('code')
  el('error').textContent=''
  el('submit').disabled=el('cancel').disabled=input.disabled=true
  try{
    const res=await fetch('/pair',{method:'POST',headers,body:input.value})
    if(res.ok){
      clearForm()
      await refresh()
      el('change').focus()
      return
    }
    el('error').textContent=({
      400:'コードが無効か期限切れです。Hub で確認し、必要なら再発行してください。',
      429:'しばらく待ってから再試行してください。',
      507:'設定を保存できません。保存先を確認してコードを再発行してください。'
    })[res.status]||'Hub に接続できません。接続先とネットワークを確認してください。'
  }catch{el('error').textContent='PC Dock に接続できません。ページを再読み込みしてください。'}
  finally{
    el('submit').disabled=el('cancel').disabled=input.disabled=false
    if(!form.hidden)input.focus()
  }
}
refresh()
setInterval(refresh,2000)
</script></html>`
}
