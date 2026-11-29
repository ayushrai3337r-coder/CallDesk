(function(){
const N=window.Native,$=s=>document.querySelector(s);
const el=(t,c,x)=>{const e=document.createElement(t);if(c)e.className=c;if(x!==undefined)e.textContent=x;return e};
const ICON={play:'<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>',pause:'<svg viewBox="0 0 24 24"><path d="M7 5h4v14H7zM13 5h4v14h-4z"/></svg>',trash:'<svg viewBox="0 0 24 24"><path d="M9 3h6l1 2h4v2H4V5h4zM6 9h12l-1 11H7z"/></svg>'};
let S={},audio=null,playingId=null,last="";

function toast(m){const t=$('#toast');t.textContent=m;t.classList.add('show');clearTimeout(toast.t);toast.t=setTimeout(()=>t.classList.remove('show'),2200)}

/* PIN lock */
let buf="";
function buildPad(){
  const p=$('#pad');
  [1,2,3,4,5,6,7,8,9,'',0,'<'].forEach(k=>{
    const b=el('button','',k==='<'?'Del':k);
    if(k==='')b.style.visibility='hidden';
    b.onclick=()=>key(k);p.appendChild(b);
  });
}
function key(k){
  if(k==='<')buf=buf.slice(0,-1);else if(buf.length<4)buf+=k;
  [...$('#dots').children].forEach((d,i)=>d.classList.toggle('f',i<buf.length));
  if(buf.length===4){
    if(N.checkPin(buf))$('#lock').classList.add('hidden');
    else{const d=$('#dots');d.classList.add('bad');setTimeout(()=>d.classList.remove('bad'),400)}
    buf="";setTimeout(()=>[...$('#dots').children].forEach(d=>d.classList.remove('f')),250);
  }
}
function lockIfNeeded(){if(N.hasPin())$('#lock').classList.remove('hidden')}

/* Status and setup */
function status(){
  const st=JSON.parse(N.status());
  const on=S.enabled&&st.perms;
  $('#dot').classList.toggle('on',on);
  $('#tog').checked=!!S.enabled;
  $('#stat').textContent=on?'Answering missed calls':(S.enabled?'Permission needed':'Call answering is off');
  $('#sub').textContent=on?('Picks up after '+S.ringSeconds+' seconds of ringing'):(S.enabled?'Allow permissions in Settings':'Turn on to answer calls you miss');
  $('#warn').classList.toggle('hidden',st.perms&&st.battery&&st.access);
  [['perms',st.perms],['batt',st.battery],['acc',st.access]].forEach(([k,v])=>{
    const t=$('#t-'+k);t.textContent=v?'Done':'Required';t.className='tag '+(v?'ok':'no');
    $('#b-'+k).classList.toggle('hidden',v);
  });
}

/* Messages */
function fmt(ts){return new Date(ts).toLocaleString([], {day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'})}
function renderList(){
  const raw=N.calls();if(raw===last)return;last=raw;
  const a=JSON.parse(raw),L=$('#list');L.textContent='';
  $('#count').textContent=a.length?a.length:'';
  $('#empty').classList.toggle('hidden',a.length>0);
  a.forEach(c=>{
    const li=el('li','item');
    const pb=el('button','ib play');pb.innerHTML=ICON.play;pb.setAttribute('aria-label','Play message');
    if(!c.file)pb.disabled=true;
    pb.onclick=()=>toggle(c.id,pb);
    const m=el('div','meta');
    m.appendChild(el('b','',c.number));
    m.appendChild(el('small','',fmt(c.time)+(c.file?'  |  '+c.duration+' sec':'  |  no recording')));
    const d=el('button','ib del');d.innerHTML=ICON.trash;d.setAttribute('aria-label','Delete message');
    d.onclick=()=>{if(playingId===c.id)stopAudio();li.classList.add('out');setTimeout(()=>{N.del(c.id);last="";renderList()},250)};
    li.append(pb,m,d);L.appendChild(li);
  });
}
function stopAudio(){if(audio){audio.pause();audio=null}document.querySelectorAll('.play').forEach(b=>{b.classList.remove('on');b.innerHTML=ICON.play});playingId=null}
function toggle(id,btn){
  if(playingId===id){stopAudio();return}
  stopAudio();
  const b64=N.audio(id);if(!b64){toast('Recording not found');return}
  audio=new Audio('data:audio/mp4;base64,'+b64);playingId=id;
  btn.classList.add('on');btn.innerHTML=ICON.pause;
  audio.onended=stopAudio;audio.play().catch(()=>{stopAudio();toast('Could not play this message')});
}

/* Settings */
function loadSettings(){
  S=JSON.parse(N.settings());
  $('#greeting').value=S.greeting;$('#lang').value=S.lang;$('#route').value=S.route||'voice';
  $('#ring').value=S.ringSeconds;$('#rsec').value=S.recordSeconds;
  $('#rv').textContent=S.ringSeconds;$('#cv').textContent=S.recordSeconds;
}
function persist(){N.save(JSON.stringify(S));status()}
$('#ring').oninput=e=>$('#rv').textContent=e.target.value;
$('#rsec').oninput=e=>$('#cv').textContent=e.target.value;
$('#save').onclick=()=>{
  S.greeting=$('#greeting').value.trim()||S.greeting;S.lang=$('#lang').value;S.route=$('#route').value;
  S.ringSeconds=+$('#ring').value;S.recordSeconds=+$('#rsec').value;
  persist();toast('Changes saved');
};
$('#tog').onchange=e=>{
  S.enabled=e.target.checked;
  if(S.enabled&&!JSON.parse(N.status()).perms){N.ask();toast('Allow all permissions to start')}
  persist();
};
$('#b-perms').onclick=()=>N.ask();
$('#b-batt').onclick=()=>N.battery();
$('#b-acc').onclick=()=>{N.access();toast('Find CallDesk and turn it on')};
$('#setpin').onclick=()=>{
  const v=$('#pin').value;
  if(v&&!/^\d{4}$/.test(v)){toast('PIN must be 4 digits');return}
  N.setPin(v);$('#pin').value='';toast(v?'PIN updated':'PIN removed');
};

/* Tabs */
document.querySelectorAll('.tabs button').forEach(b=>b.onclick=()=>{
  document.querySelectorAll('.tabs button').forEach(x=>x.classList.toggle('on',x===b));
  document.querySelectorAll('.view').forEach(v=>v.classList.toggle('on',v.id===b.dataset.v));
  scrollTo(0,0);status();renderList();
});

document.addEventListener('visibilitychange',()=>{if(document.hidden)lockIfNeeded();else{status();renderList()}});
buildPad();loadSettings();status();renderList();lockIfNeeded();
})();
