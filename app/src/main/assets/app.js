(function(){
const N=window.Native,$=s=>document.querySelector(s);
const el=(t,c,x)=>{const e=document.createElement(t);if(c)e.className=c;if(x!==undefined)e.textContent=x;return e};
const svg=p=>'<svg viewBox="0 0 24 24"><path d="'+p+'"/></svg>';
const IC={
 phone:svg('M6.6 10.8a15 15 0 0 0 6.6 6.6l2.2-2.2c.3-.3.7-.4 1-.2 1.1.4 2.3.6 3.6.6.6 0 1 .4 1 1V20c0 .6-.4 1-1 1A17 17 0 0 1 3 4c0-.6.4-1 1-1h3.5c.6 0 1 .4 1 1 0 1.3.2 2.5.6 3.6.1.3 0 .7-.2 1z'),
 back:svg('M22 3H7a2 2 0 0 0-1.6.9L0 12l5.4 8.1A2 2 0 0 0 7 21h15a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm-3 12.6L17.6 17 14 13.4 10.4 17 9 15.6 12.6 12 9 8.4 10.4 7 14 10.6 17.6 7 19 8.4 15.4 12z'),
 person:svg('M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-3.3 0-8 1.7-8 5v1h16v-1c0-3.3-4.7-5-8-5z'),
 play:svg('M8 5v14l11-7z'),pause:svg('M7 5h4v14H7zM13 5h4v14h-4z'),
 trash:svg('M9 3h6l1 2h4v2H4V5h4zM6 9h12l-1 11H7z'),
 keys:svg('M4 3h4v4H4zM10 3h4v4h-4zM16 3h4v4h-4zM4 9h4v4H4zM10 9h4v4h-4zM16 9h4v4h-4zM4 15h4v4H4zM10 15h4v4h-4zM16 15h4v4h-4z'),
 rec:svg('M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm.5 5v5.2l4.3 2.6-.8 1.3L11 13V7z'),
 msg:svg('M4 4h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H8l-4 4V6a2 2 0 0 1 2-2z'),
 set:svg('M19.4 13a7.5 7.5 0 0 0 0-2l2.1-1.6-2-3.5-2.5 1a7.700 7.700 0 0 0-1.700-1L15 3.200h-4l-.4 2.700a7.700 7.700 0 0 0-1.700 1l-2.500-1-2 3.500L6.600 11a7.500 7.500 0 0 0 0 2l-2.100 1.600 2 3.500 2.500-1a7.700 7.700 0 0 0 1.700 1l.4 2.700h4l.4-2.700a7.700 7.700 0 0 0 1.700-1l2.500 1 2-3.500zM12 15.500a3.500 3.500 0 1 1 0-7 3.500 3.500 0 0 1 0 7z')
};
let S={},num="",audio=null,playingId=null,lastMsg="",lastRec="";

function toast(m){const t=$('#toast');t.textContent=m;t.classList.add('show');clearTimeout(toast.t);toast.t=setTimeout(()=>t.classList.remove('show'),2300)}

/* PIN lock */
let buf="";
function buildPad(){
  const p=$('#pad');
  [1,2,3,4,5,6,7,8,9,'',0,'<'].forEach(k=>{
    const b=el('button','',k==='<'?'Del':k);
    if(k==='')b.style.visibility='hidden';
    b.onclick=()=>pinKey(k);p.appendChild(b);
  });
}
function pinKey(k){
  if(k==='<')buf=buf.slice(0,-1);else if(buf.length<4)buf+=k;
  [...$('#dots').children].forEach((d,i)=>d.classList.toggle('f',i<buf.length));
  if(buf.length===4){
    if(N.checkPin(buf))$('#lock').classList.add('hidden');
    else{const d=$('#dots');d.classList.add('bad');setTimeout(()=>d.classList.remove('bad'),400)}
    buf="";setTimeout(()=>[...$('#dots').children].forEach(d=>d.classList.remove('f')),250);
  }
}
function lockIfNeeded(){if(N.hasPin())$('#lock').classList.remove('hidden')}

/* Navigation */
const TABS=[['v-keys','Keypad','keys'],['v-rec','Recents','rec'],['v-msg','Messages','msg'],['v-set','Settings','set']];
function buildNav(){
  const n=$('#nav');
  TABS.forEach(([id,label,ic],i)=>{
    const b=el('button',i===0?'on':'');b.dataset.v=id;
    const p=el('span','pl');p.innerHTML=IC[ic];b.append(p,el('span','',label));
    b.onclick=()=>show(id);n.appendChild(b);
  });
}
function show(id){
  document.querySelectorAll('.nav button').forEach(b=>b.classList.toggle('on',b.dataset.v===id));
  document.querySelectorAll('.view').forEach(v=>v.classList.toggle('on',v.id===id));
  scrollTo(0,0);refresh();
}

/* Keypad */
const KEYS=[['1',''],['2','ABC'],['3','DEF'],['4','GHI'],['5','JKL'],['6','MNO'],['7','PQRS'],['8','TUV'],['9','WXYZ'],['*',''],['0','+'],['#','']];
function buildKeys(){
  const k=$('#keys');
  KEYS.forEach(([d,l])=>{
    const b=el('button','k');b.append(el('span','d',d),el('span','l',l));
    b.onclick=()=>{if(num.length<20){num+=d;upd()}};k.appendChild(b);
  });
  $('#back').innerHTML=IC.back;$('#call').innerHTML=IC.phone;
  const bk=$('#back');let t;
  bk.onclick=()=>{num=num.slice(0,-1);upd()};
  bk.addEventListener('touchstart',()=>{t=setTimeout(()=>{num="";upd()},550)},{passive:true});
  bk.addEventListener('touchend',()=>clearTimeout(t));
  $('#call').onclick=()=>{if(!num){toast('Enter a number first');return}N.dial(num)};
}
function upd(){$('#num').textContent=num;$('#back').classList.toggle('hidden',!num)}
window.prefill=()=>{const n=N.initial();if(n){num=n;upd();show('v-keys')}};

/* Status */
function refresh(){
  const st=JSON.parse(N.status());
  const on=S.enabled&&st.perms&&st.role;
  $('#tog').checked=!!S.enabled;
  $('#stat').textContent=on?'Assistant is on':'Assistant is off';
  $('#sub').textContent=on?('Picks up after '+S.ringSeconds+' seconds of ringing'):'Answers calls you miss';
  $('#warn').classList.toggle('hidden',!(S.enabled&&!(st.perms&&st.role)));
  [['role',st.role],['perms',st.perms],['batt',st.battery]].forEach(([k,v])=>{
    const t=$('#t-'+k);t.textContent=v?'On':'Needed';t.className='tag '+(v?'ok':'no');$('#b-'+k).classList.toggle('hidden',v);
  });
  recents(st.perms);msgs();
}
window.refresh=refresh;

/* Recents */
const TYPE={1:['Incoming',''],2:['Outgoing',''],3:['Missed','miss'],4:['Voicemail',''],5:['Declined','miss'],6:['Blocked','miss']};
function when(ts){const d=new Date(ts),n=new Date();return d.toDateString()===n.toDateString()?d.toLocaleTimeString([], {hour:'2-digit',minute:'2-digit'}):d.toLocaleDateString([], {day:'numeric',month:'short'})}
function recents(perm){
  const raw=N.recents();const key=raw+perm;if(key===lastRec)return;lastRec=key;
  const a=JSON.parse(raw),L=$('#rlist');L.textContent='';
  const e=$('#rempty');e.classList.toggle('hidden',a.length>0);
  e.textContent=perm?'No recent calls.':'Allow permissions in Settings to see recent calls.';
  a.forEach(r=>{
    const t=TYPE[r.t]||['Call',''];
    const li=el('li','row');
    const av=el('div','av');av.innerHTML=IC.person;
    const m=el('div','meta');m.appendChild(el('b','',r.name||r.n||'Unknown'));
    m.appendChild(el('small',t[1],t[0]+(r.name&&r.n?'  '+r.n:'')+'  '+when(r.d)));
    const c=el('button','ib');c.innerHTML=IC.phone;c.setAttribute('aria-label','Call');
    c.onclick=()=>{if(r.n)N.dial(r.n)};
    li.append(av,m,c);L.appendChild(li);
  });
}

/* Messages */
function fmt(ts){return new Date(ts).toLocaleString([], {day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'})}
function msgs(){
  const raw=N.calls();if(raw===lastMsg)return;lastMsg=raw;
  const a=JSON.parse(raw),L=$('#list');L.textContent='';
  $('#empty').classList.toggle('hidden',a.length>0);
  a.forEach(c=>{
    const li=el('li','row');
    const pb=el('button','ib pl');pb.innerHTML=IC.play;pb.setAttribute('aria-label','Play message');
    if(!c.file)pb.disabled=true;
    pb.onclick=()=>toggle(c.id,pb);
    const m=el('div','meta');m.appendChild(el('b','',c.number));
    m.appendChild(el('small','',fmt(c.time)+(c.file?'  '+c.duration+' sec':'  No recording')));
    const d=el('button','ib rm');d.innerHTML=IC.trash;d.setAttribute('aria-label','Delete message');
    d.onclick=()=>{if(playingId===c.id)stopAudio();li.classList.add('out');setTimeout(()=>{N.del(c.id);lastMsg="";msgs()},230)};
    li.append(pb,m,d);L.appendChild(li);
  });
}
function stopAudio(){if(audio){audio.pause();audio=null}document.querySelectorAll('.pl').forEach(b=>{b.classList.remove('on');if(b.tagName==='BUTTON'&&b.classList.contains('ib'))b.innerHTML=IC.play});playingId=null}
function toggle(id,btn){
  if(playingId===id){stopAudio();return}
  stopAudio();
  const b64=N.audio(id);if(!b64){toast('Recording not found');return}
  audio=new Audio('data:audio/mp4;base64,'+b64);playingId=id;
  btn.classList.add('on');btn.innerHTML=IC.pause;
  audio.onended=stopAudio;audio.play().catch(()=>{stopAudio();toast('Could not play this message')});
}

/* Settings */
function loadSettings(){
  S=JSON.parse(N.settings());
  $('#greeting').value=S.greeting;$('#lang').value=S.lang;$('#route').value=S.route||'voice';
  $('#ring').value=S.ringSeconds;$('#rsec').value=S.recordSeconds;
  $('#rv').textContent=S.ringSeconds;$('#cv').textContent=S.recordSeconds;
}
function persist(){N.save(JSON.stringify(S));refresh()}
$('#ring').oninput=e=>$('#rv').textContent=e.target.value;
$('#rsec').oninput=e=>$('#cv').textContent=e.target.value;
$('#save').onclick=()=>{
  S.greeting=$('#greeting').value.trim()||S.greeting;S.lang=$('#lang').value;S.route=$('#route').value;
  S.ringSeconds=+$('#ring').value;S.recordSeconds=+$('#rsec').value;
  persist();toast('Saved');
};
$('#tog').onchange=e=>{
  S.enabled=e.target.checked;
  const st=JSON.parse(N.status());
  if(S.enabled&&!st.role){toast('Set CallDesk as your default phone app first');show('v-set')}
  else if(S.enabled&&!st.perms)N.ask();
  persist();
};
$('#b-role').onclick=()=>N.role();
$('#b-perms').onclick=()=>N.ask();
$('#b-batt').onclick=()=>N.battery();
$('#setpin').onclick=()=>{
  const v=$('#pin').value;
  if(v&&!/^\d{4}$/.test(v)){toast('PIN must be 4 digits');return}
  N.setPin(v);$('#pin').value='';toast(v?'PIN updated':'PIN removed');
};

document.addEventListener('visibilitychange',()=>{if(document.hidden)lockIfNeeded();else refresh()});
buildPad();buildNav();buildKeys();loadSettings();refresh();lockIfNeeded();window.prefill();
})();
