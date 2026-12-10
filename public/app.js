/* clipup page: everything is saved on the Play server through /api */
"use strict";
const $=id=>document.getElementById(id);
const el=(t,c,x)=>{const e=document.createElement(t);if(c)e.className=c;if(x!==undefined)e.textContent=x;return e};
const EM=["📎","🖊️","🚪","🔥","⚡","🛷","🚐","🎤","🎸","🎧","📷","🪴","⛺","🛴","🎮","📚","🎁","🏡"];
const CATS=["All","Tech","Home","Fun","Outdoors","Fashion","Books","Music","Sports","Toys & games","Art & crafts","Vehicles","Tools","Food & drink","Experiences & services","Other"];

let S={signedIn:false,loading:true},lastJson="",tab=0,cat="All",q="",curRoom=null;
const ME=()=>S.me;
const dIdx=()=>S.me.curIdx;
const cur=()=>S.me.chain[S.me.curIdx];
const P=u=>{const n=(u==="you"?S.me.name:u);return (S.profiles&&S.profiles[n])||{n:n,av:"🙂",m:0,t:0,c:0,r:0,rc:0,v:false,rt:"",rv:[],place:"",me:false}};
const findOffer=id=>(S.offers||[]).find(o=>o.id===id);

/* ---------- talking to the server ---------- */
async function api(path,body){
  const opt={method:body===undefined?"GET":"POST",headers:{"X-Requested-With":"clipup"},credentials:"same-origin"};
  if(body!==undefined){opt.headers["Content-Type"]="application/json";opt.body=JSON.stringify(body)}
  let r;try{r=await fetch(path,opt)}catch(e){throw new Error("Can't reach the server. Check your connection.")}
  let j={};try{j=await r.json()}catch(e){}
  if(r.status===401){setState({signedIn:false});throw new Error(j.error||"Please sign in.")}
  if(!r.ok)throw new Error(j.error||("Something went wrong (error "+r.status+"). Try again."));
  return j}
/** POST an action; on success update the page, show msg, then run after(). */
function go(path,body,msg,after){
  return api(path,body||{}).then(j=>{setState(j);if(msg)toast(msg);if(after)after(j);return j}).catch(e=>{toast(e.message);return null})}
const doA=(a,b,msg,after)=>go("/api/do/"+a,b,msg,after);
const offA=(id,a,b,msg,after)=>go("/api/offers/"+encodeURIComponent(id)+"/"+a,b,msg,after);

function setState(j,fromPoll){
  const js=JSON.stringify(j);if(js===lastJson)return;
  if(S.signedIn&&j.signedIn&&S.me&&j.me&&S.me.name===j.me.name)notifyChanges(S,j);
  S=j;lastJson=js;
  if(fromPoll){
    updateBadge();
    if(curRoom&&findOffer(curRoom))room(curRoom,true,true);
    const a=document.activeElement;const typing=a&&$("m").contains(a)&&/INPUT|TEXTAREA|SELECT/.test(a.tagName);
    if(tab===2&&!typing)render();
    return}
  render();
  if(curRoom&&findOffer(curRoom)&&$("md").classList.contains("open"))room(curRoom,true,true)}
function notifyChanges(a,b){
  const old={};(a.offers||[]).forEach(o=>old[o.id]=o);
  for(const o of b.offers||[]){const p=old[o.id];
    if(!p){if(o.dir==="in"&&o.status==="pending"){toast("New offer from "+o.who);return}continue}
    if(p.status==="pending"&&o.status==="accepted"&&o.dir==="out"){toast(o.who+" accepted your offer");return}
    if(p.status!=="done"&&o.status==="done"){toast("Trade with "+o.who+" is done. Your chain moved up!");return}
    if(o.meet&&o.meet.mine&&o.meet.status==="confirmed"&&(!p.meet||p.meet.status!=="confirmed")){toast(o.who+" confirmed the meetup");return}
    if(o.meet&&!o.meet.mine&&(!p.meet||p.meet.when!==o.meet.when||p.meet.place!==o.meet.place)){toast(o.who+" proposed a meetup");return}
    if(o.chat.length>p.chat.length&&o.chat[o.chat.length-1].f==="them"&&curRoom!==o.id){toast("New message from "+o.who);return}}
  const pa=a.profiles&&a.profiles[a.me.name],pb=b.profiles&&b.profiles[b.me.name];
  if(pa&&pb&&pb.rc>pa.rc&&pb.rv[0])toast(pb.rv[0][0]+" left you a "+pb.rv[0][2]+"-star review")}
async function poll(){if(!S.signedIn||document.hidden)return;try{setState(await api("/api/state"),true)}catch(e){}}
setInterval(poll,3000);

/* ---------- small helpers ---------- */
function toast(m){const t=$("toast");t.textContent=m;t.classList.add("on");clearTimeout(toast.h);toast.h=setTimeout(()=>t.classList.remove("on"),2600)}
const safeUrl=u=>/^https?:\/\//i.test(u||"");
function modal(build){curRoom=null;const s=$("sh");s.textContent="";build(s);$("md").classList.add("open")}
const closeM=()=>{curRoom=null;$("md").classList.remove("open")};
$("md").onclick=e=>{if(e.target.id==="md")closeM()};
document.addEventListener("keydown",e=>{if(e.key==="Escape")closeM()});
function btn(c,t,f){const b=el("button",c,t);b.onclick=f;return b}
function pathRow(arr){const p=el("div","path");arr.forEach(x=>p.appendChild(el("span","",x)));return p}
function readPhoto(f,cb){const r=new FileReader();r.onload=()=>{const im=new Image();im.onload=()=>{const k=Math.min(1,640/Math.max(im.width,im.height));const c=document.createElement("canvas");c.width=Math.round(im.width*k);c.height=Math.round(im.height*k);c.getContext("2d").drawImage(im,0,0,c.width,c.height);cb(c.toDataURL("image/jpeg",.72))};im.onerror=()=>toast("Could not read that image");im.src=r.result};r.readAsDataURL(f)}
function pf(o){const w=el("div","fp");const img=el("img");img.alt="Item photo";img.hidden=!o.photo;if(o.photo)img.src=o.photo;const i=el("input");i.type="file";i.accept="image/*";i.setAttribute("aria-label","Add a photo");i.onchange=()=>{if(i.files[0])readPhoto(i.files[0],d=>{o.photo=d;img.src=d;img.hidden=false})};w.append(img,i);return w}
function catSel(){const s=el("select");CATS.slice(1).forEach(x=>s.appendChild(new Option(x,x)));s.value="Other";s.setAttribute("aria-label","Category");s.style.marginTop="8px";return s}
function descBox(){const t=el("textarea");t.placeholder="Describe it: condition, size, anything a trader should know";t.maxLength=300;t.setAttribute("aria-label","Description");return t}
function locLine(p){const near=p.km!=null&&p.km<=5;return el("div","mut loc"+(near?" near":""),"📍 "+(p.place||"Location not shared")+(p.km!=null?" · "+(p.km<1?"under 1 km":p.km.toFixed(1)+" km")+" away · "+p.dir:""))}

/* ---------- sign in ---------- */
function auth(m){
  const c=el("div","card auth");c.appendChild(el("div","big","📎"));c.appendChild(el("h2","","Welcome to clipup"));
  c.appendChild(el("p","mut","Trade a red paper clip up to something big. Sign in, or create an account to start your chain."));
  const n=el("input");n.placeholder="Username";n.autocomplete="username";n.maxLength=20;n.setAttribute("aria-label","Username");
  const p=el("input");p.type="password";p.placeholder="Password (6+ characters)";p.autocomplete="current-password";p.setAttribute("aria-label","Password");
  c.append(n,p);
  const send=(path)=>{if(!n.value.trim()||!p.value){toast("Enter a username and password");return}
    api(path,{name:n.value.trim(),password:p.value}).then(j=>{tab=0;setState(j);toast(path.endsWith("signup")?"Welcome to clipup, "+j.me.name+"!":"Welcome back, "+j.me.name)}).catch(e=>toast(e.message))};
  p.onkeydown=e=>{if(e.key==="Enter")send("/api/login")};
  const r=el("div","row");r.style.marginTop="12px";r.append(btn("pill","Sign in",()=>send("/api/login")),btn("pill g","Create account",()=>send("/api/signup")));c.appendChild(r);
  c.appendChild(el("p","mut","Usernames: 3 to 20 letters, numbers, dots or underscores."));
  m.appendChild(c)}

/* ---------- location ---------- */
function locModal(){
  modal(s=>{s.appendChild(el("h2","","Where are you?"));
    s.appendChild(el("p","mut","Add your area or city. Traders see only this name and a rough distance, never your address."));
    const i=el("input");i.placeholder="Area or city";i.maxLength=60;i.value=ME().loc.label;i.style.width="100%";i.setAttribute("aria-label","Your area or city");s.appendChild(i);
    const r=el("div","row");r.style.marginTop="12px";
    const fin=(lat,lng)=>{const v=i.value.trim()||(lat!=null?"Current location":"");if(!v){toast("Type your area first");return}
      const body={label:v};if(lat!=null){body.lat=lat;body.lng=lng}doA("location",body,"Location set",closeM)};
    r.append(btn("pill","Save",()=>fin(null,null)),btn("pill g","Use my current location",()=>{if(!navigator.geolocation){toast("Location is not available here. Type your area instead.");return}navigator.geolocation.getCurrentPosition(p=>fin(p.coords.latitude,p.coords.longitude),()=>toast("Could not get your location. Type your area instead."),{timeout:8000})}),btn("pill g","Cancel",closeM));s.appendChild(r);
    if(ME().loc.label){const rm=btn("pill g","Remove my location",()=>doA("location",{label:""},"Location removed",closeM));rm.style.marginTop="10px";s.appendChild(rm)}
    s.appendChild(el("p","mut","Use my current location gives exact distances to other members who did the same."))})}

/* ---------- content rules (the server checks these again) ---------- */
const BAN=[
["Sexual or adult items are not allowed on clipup.",/\b(sex(ual)?\s?toys?|adult\s?toys?|vibrators?|dildos?|porn\w*|erotic\w*|nsfw|fetish\w*|escorts?)\b/i],
["Firearms, ammunition and explosives are not allowed on clipup.",/\b(guns?|firearms?|pistols?|rifles?|revolvers?|shotguns?|handguns?|ammo|ammunition|bullets?|grenades?|explosives?|bombs?|dynamite)\b/i],
["Illegal drugs are not allowed on clipup.",/\b(cocaine|heroin|meth|methamphetamine|marijuana|cannabis|weed|mdma|ecstasy|opium|drugs?)\b/i],
["Stolen, fake or counterfeit goods are not allowed on clipup.",/\b(stolen|counterfeit|forged|fake\s+(id|passport|money|currency))\b/i],
["Weapons made to hurt people are not allowed on clipup.",/\b(switchblades?|flick\s?knives?|butterfly\s?knives?|brass\s?knuckles?|knuckle\s?dusters?|throwing\s?(stars?|knives)|shurikens?|tasers?|stun\s?guns?|pepper\s?spray)\b/i]];
const RESTR=/\b(swords?|katanas?|sabres?|sabers?|daggers?|knife|knives|machetes?|blades?|scimitars?|rapiers?|bayonets?|axes?|hatchets?|tomahawks?|kukri|khukuri)\b/i;
const clean=t=>t.replace(/\b(glue|nail|heat|water|staple|spray|caulk(ing)?|grease|soldering|hot[\s-]glue)\s+guns?\b/gi,"").replace(/\bweed\s+(trimmer|whacker|eater|killer)s?\b/gi,"").replace(/\bbath\s+bombs?\b/gi,"");
function banned(t){const x=clean(t);for(const [m,re] of BAN)if(re.test(x))return m;return ""}
function gate(name,desc,ok){const t=name+" "+desc,b=banned(t);
  if(b){modal(s=>{s.appendChild(el("h2","","This item can’t be listed"));s.appendChild(el("p","mut",b+" Please change the name or description, or pick something else."));s.appendChild(btn("pill","Okay",closeM))});return}
  if(RESTR.test(clean(t))){restrictedModal(ok);return}
  ok(false)}
function restrictedModal(ok){
  modal(s=>{s.appendChild(el("h2","","Restricted item"));
    s.appendChild(el("p","mut","Blades are only allowed as display or collectible pieces. Tick each one to continue."));
    const ck=[];["This is a display or collectible piece, not a tool or weapon for use","I’m allowed to own and trade it where I live","I will only trade it in person, in a busy public place"].forEach(t=>{const l=el("label");const i=el("input");i.type="checkbox";i.onchange=()=>{go2.disabled=!ck.every(x=>x.checked)};ck.push(i);l.append(i,document.createTextNode(t));s.appendChild(l)});
    const r=el("div","row");r.style.marginTop="12px";
    const go2=btn("pill","Confirm and continue",()=>{closeM();ok(true)});go2.disabled=true;
    r.append(go2,btn("pill g","Cancel",closeM));s.appendChild(r)})}
function rulesModal(){modal(s=>{s.appendChild(el("h2","","What can be traded"));
  const add=(h,t)=>{const b=el("b","",h);b.style.cssText="display:block;margin-top:10px";s.appendChild(b);s.appendChild(el("p","mut",t))};
  add("Not allowed","Sexual or adult items. Firearms, ammunition and explosives. Illegal drugs. Stolen, fake or counterfeit goods. Weapons made to hurt people.");
  add("Allowed with a confirmation","Display and collectible swords, katanas, daggers, antique blades and replicas. You confirm it is a collectible, that you may legally own and trade it, and that you will trade only in person in a busy public place. Everyday knives and working blades are not allowed.");
  add("Everything else","Items, services and experiences are all fine. If something looks wrong, tap Report.");
  add("Local laws","Laws differ by country and region. You are responsible for following the rules where you live.");
  const r=el("div","row");r.style.marginTop="12px";r.appendChild(btn("pill","Got it",closeM));s.appendChild(r)})}
function reportModal(u,item){
  modal(s=>{s.appendChild(el("h2","","Report this listing"));s.appendChild(el("p","mut",u+" · "+item));
    const sel=el("select");["Sexual or adult item","Weapon or dangerous item","Illegal or stolen goods","Scam or fake item","Something else"].forEach(x=>sel.appendChild(new Option(x,x)));sel.setAttribute("aria-label","Reason");sel.style.width="100%";s.appendChild(sel);
    const nt=descBox();nt.placeholder="Anything else we should know? (optional)";s.appendChild(nt);
    const r=el("div","row");r.style.marginTop="12px";
    r.append(btn("pill","Send report",()=>doA("report",{u:u,item:item,reason:sel.value,note:nt.value.trim()},"Report sent. This listing is now hidden for you.",closeM)),btn("pill g","Cancel",closeM));s.appendChild(r)})}

/* ---------- Discover ---------- */
function discover(m){
  m.appendChild(el("h2","","What people have, and what they want"));
  const lc=el("div","card");lc.style.cssText="display:flex;gap:10px;align-items:center;flex-wrap:wrap";
  const lt=el("div");lt.style.flex="1 1 160px";const L=ME().loc.label;
  lt.appendChild(el("b","",L?"📍 "+L:"📍 Set your location"));
  lt.appendChild(el("div","mut",L?"Distances are measured from here, and the nearest items come first automatically. Only your area name and rough distance are shown to others.":"Set it and the nearest items show first, with how far each one is."));
  lc.appendChild(lt);lc.appendChild(btn("pill g",L?"Change":"Set location",locModal));
  m.appendChild(lc);const rl=btn("pill g","Trading rules",rulesModal);rl.style.cssText="margin:0 0 12px;padding:6px 14px;font-size:.85rem";m.appendChild(rl);
  const f=el("input","f");f.placeholder="Search items";f.value=q;f.setAttribute("aria-label","Search items");f.style.width="100%";f.style.marginBottom="10px";
  f.oninput=()=>{q=f.value;list()};m.appendChild(f);
  const ch=el("div","chips");CATS.forEach(c=>ch.appendChild(btn(c===cat?"on":"",c,()=>{cat=c;render()})));m.appendChild(ch);
  const box=el("div");m.appendChild(box);
  function card(t,mine){
    const c=el("div","card");const h=el("div","hd");h.appendChild(el("div","av",mine?"🙂":t.av));
    const w=el("div");w.appendChild(el("b","",mine?"you":t.u));w.appendChild(el("div","mut",mine?"Your listing"+(cur().cat?" · "+cur().cat:""):"Trade "+(t.chain.length-1)+" · "+t.cat));h.appendChild(w);c.appendChild(h);
    if(!mine){const trw=el("div");trw.style.margin="4px 0 4px 52px";trw.appendChild(trustBtn(t.u));c.appendChild(trw)}
    const it0=mine?cur():t;
    const hv=el("div","have");hv.appendChild(el("div","e",it0.e));const d=el("div");d.appendChild(el("span","mut","Has"));d.appendChild(el("b","",it0.item));d.appendChild(el("span","mut","Looking for: "+(mine?(ME().want||"Open to offers"):t.want)));hv.appendChild(d);c.appendChild(hv);
    if(it0.photo){const im=el("img","ph");im.src=it0.photo;im.alt=it0.item;c.appendChild(im)}
    if(it0.desc)c.appendChild(el("p","dsc",it0.desc));
    if(it0.restricted)c.appendChild(el("span","tag warn","⚠️ Restricted · collectible, in-person only"));
    if(mine)c.appendChild(el("div","mut loc","📍 "+(L||"Add your location so traders know where you are")));else c.appendChild(locLine(P(t.u)));
    c.appendChild(pathRow(mine?ME().chain.slice(0,dIdx()+1).map(x=>x.e):t.chain));
    if(!mine){c.appendChild(btn("pill","Offer a trade",()=>offerModal(t)));const rp=btn("pill g","Report",()=>reportModal(t.u,t.item));rp.style.marginLeft="8px";c.appendChild(rp)}
    return c}
  function list(){box.textContent="";const qq=q.toLowerCase();
    if(ME().chain.length&&ME().listed&&ME().done==null&&(cat==="All"||cur().cat===cat)&&(!q||(cur().item+(cur().desc||"")).toLowerCase().includes(qq)))box.appendChild(card(null,true));
    const r=S.traders.filter(t=>(cat==="All"||t.cat===cat)&&(!q||(t.item+t.want+t.u+(P(t.u).place||"")+(t.desc||"")).toLowerCase().includes(qq)));
    if(L){const km=t=>{const k=P(t.u).km;return k==null?Infinity:k};r.sort((a,b)=>km(a)-km(b));let g="";
      r.forEach(t=>{const k=km(t);const n=k<=5?"Near you":k<=15?"In your area":k<Infinity?"Farther away":"Distance unknown";if(n!==g){g=n;const hh=el("div","mut",n);hh.style.cssText="font-weight:800;margin:14px 2px 8px";box.appendChild(hh)}box.appendChild(card(t))})}
    else r.forEach(t=>box.appendChild(card(t)));
    if(!r.length)box.appendChild(el("p","mut","Nothing matches yet."))}
  list()}

/* ---------- profiles and trust ---------- */
const lvlOf=p=>p.t<3?"New":(p.t>=50&&p.r>=4.7?"Top trader":(p.t>=10&&p.r>=4.3?"Trusted":"Active"));
const ms=m=>m<1?"new":m<12?m+" mo":Math.floor(m/12)+" yr";
function monthsTxt(m){if(m<1)return "Joined this month";if(m<12)return m+(m===1?" month":" months");const y=Math.floor(m/12),r=m%12;return y+(y===1?" year":" years")+(r?" "+r+(r===1?" month":" months"):"")}
function trustBtn(u,back){const p=P(u);return btn("tag tl",(p.v?"✅ ":"")+"⭐ "+(p.r?p.r.toFixed(1):"–")+" · "+p.t+(p.t===1?" trade":" trades")+" · "+ms(p.m)+" · "+lvlOf(p),()=>profileModal(u,back))}
function profileModal(u,back){const p=P(u);const lv=lvlOf(p);
  modal(s=>{
    const h=el("div","hd");h.appendChild(el("div","av",p.av));const w=el("div");w.appendChild(el("b","",p.me?"Your profile · "+p.n:p.n));w.appendChild(el("div","mut",p.m<1?"Joined this month":"Member for "+monthsTxt(p.m).toLowerCase()));h.appendChild(w);
    const tg=el("span","tag "+(lv==="New"?"pending":"accepted"),lv);tg.style.marginLeft="auto";h.appendChild(tg);s.appendChild(h);
    const g=el("div");g.style.cssText="display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin:14px 0";
    const stat=(a,b2)=>{const d=el("div");d.style.cssText="background:var(--bg);border-radius:14px;padding:10px;text-align:center";const x=el("b","",a);x.style.cssText="display:block;font-size:1.2rem";d.appendChild(x);d.appendChild(el("span","mut",b2));g.appendChild(d)};
    stat(p.t,"completed trades");stat(p.t+p.c?Math.round(p.t/(p.t+p.c)*100)+"%":"–","finished");stat(p.r?p.r.toFixed(1)+" ⭐":"–",p.rc+(p.rc===1?" review":" reviews"));s.appendChild(g);
    const info=[p.c?p.c+" cancelled "+(p.c===1?"trade":"trades"):"No cancelled trades",p.v?"✅ Verified":"Not verified yet"];if(p.rt)info.push("💬 Usually replies "+p.rt);
    info.forEach(x=>{const d=el("div","mut",x);d.style.marginBottom="2px";s.appendChild(d)});
    const rh=el("b","","Reviews");rh.style.cssText="display:block;margin-top:14px";s.appendChild(rh);
    if(!p.rv.length)s.appendChild(el("p","mut",p.t<3?"New trader. Reviews will show up after the first trades.":"No reviews yet."));
    p.rv.slice(0,5).forEach(x=>{const d=el("div");d.style.cssText="padding:8px 0;border-top:1px solid var(--line)";d.appendChild(el("b","",x[0]+"  "+"★".repeat(x[2])+"☆".repeat(5-x[2])));if(x[1])d.appendChild(el("div","mut",x[1]));s.appendChild(d)});
    const lg=el("p","mut","New: under 3 trades. Trusted: 10+ trades and 4.3+ rating. Top trader: 50+ trades and 4.7+.");lg.style.marginTop="12px";s.appendChild(lg);
    const r=el("div","row");r.style.marginTop="10px";
    if(p.me&&!p.v)r.appendChild(btn("pill ok","Verify my phone",()=>verifyModal(u,back)));
    r.appendChild(btn("pill g",back?"Back":"Close",back||closeM));
    if(p.me)r.appendChild(btn("pill g","Log out",()=>api("/api/logout",{}).then(j=>{closeM();setState(j);toast("Logged out")}).catch(e=>toast(e.message))));
    s.appendChild(r)})}
function verifyModal(u,back){
  modal(s=>{s.appendChild(el("h2","","Verify your phone"));
    s.appendChild(el("p","mut","We send a 6-digit code to confirm the number is yours. Your number is not shown on your profile."));
    const pi=el("input");pi.type="tel";pi.placeholder="Phone number";pi.maxLength=20;pi.style.width="100%";pi.setAttribute("aria-label","Phone number");s.appendChild(pi);
    const info=el("p","dsc","");info.hidden=true;s.appendChild(info);
    const ci=el("input");ci.placeholder="Enter the 6-digit code";ci.inputMode="numeric";ci.maxLength=6;ci.style.cssText="width:100%;margin-top:8px";ci.hidden=true;ci.setAttribute("aria-label","Code");s.appendChild(ci);
    const r=el("div","row");r.style.marginTop="12px";
    const send=btn("pill","Send code",()=>{if(pi.value.replace(/\D/g,"").length<7){toast("Enter a valid phone number");return}
      api("/api/do/verifySend",{phone:pi.value}).then(j=>{info.textContent="Demo: no real text is sent yet. Your code is "+j.extra.demoCode+".";info.hidden=false;ci.hidden=false;send.hidden=true;chk.hidden=false;ci.focus()}).catch(e=>toast(e.message))});
    const chk=btn("pill ok","Verify",()=>doA("verifyCheck",{code:ci.value.trim()},"Phone verified",()=>profileModal(u,back)));chk.hidden=true;
    r.append(send,chk,btn("pill g","Cancel",()=>profileModal(u,back)));s.appendChild(r)})}
function rateModal(o,thenUpdate){let st=5;
  const after=()=>{closeM();if(thenUpdate)newItemModal()};
  modal(s=>{s.appendChild(el("h2","","How did the trade go?"));s.appendChild(el("p","mut","Rate your trade with "+o.who+". Reviews help others decide who to trade with."));
    const row=el("div","row");const bs=[];const paint=()=>bs.forEach((b,i)=>{b.textContent=i<st?"★":"☆"});
    for(let i=1;i<=5;i++){const b=btn("",i<=st?"★":"☆",()=>{st=i;paint()});b.style.cssText="font-size:2rem;color:var(--amber)";b.setAttribute("aria-label",i+" stars");bs.push(b);row.appendChild(b)}
    s.appendChild(row);
    const ci=el("input");ci.placeholder="Add a short comment (optional)";ci.maxLength=120;ci.style.cssText="width:100%;margin-top:8px";ci.setAttribute("aria-label","Comment");s.appendChild(ci);
    const r=el("div","row");r.style.marginTop="12px";
    r.append(btn("pill","Submit review",()=>offA(o.id,"review",{stars:st,comment:ci.value.trim()},"Thanks for the review",after)),btn("pill g","Not now",after));s.appendChild(r)})}

/* ---------- offers ---------- */
function offerModal(t){
  if(!ME().chain.length){toast("Start your chain first");tab=1;render();return}
  if(ME().done!=null){toast("Your chain is finished. Add a new item on My chain to trade again.");tab=1;render();return}
  if(!ME().listed){toast("Trading is paused. Tap Resume trading on My chain to make offers.");tab=1;render();return}
  modal(s=>{
    s.appendChild(el("h2","","Offer a trade to "+t.u));s.appendChild(trustBtn(t.u,()=>offerModal(t)));s.appendChild(locLine(P(t.u)));if(ME().loc.label)s.appendChild(el("div","mut","Your offer will be sent from 📍 "+ME().loc.label));
    const a=el("div","have");a.appendChild(el("div","e",cur().e));const d=el("div");d.appendChild(el("span","mut","You give"));d.appendChild(el("b","",cur().item));a.appendChild(d);s.appendChild(a);
    const b=el("div","have");b.appendChild(el("div","e",t.e));const d2=el("div");d2.appendChild(el("span","mut","You get"));d2.appendChild(el("b","",t.item));b.appendChild(d2);s.appendChild(b);
    const msg=el("input","f");msg.value="Fair swap?";msg.maxLength=200;msg.style.width="100%";msg.setAttribute("aria-label","Message");s.appendChild(msg);
    const r=el("div","row");r.style.marginTop="12px";
    r.appendChild(btn("pill","Send offer",()=>doA("offer",{to:t.u,msg:msg.value},"Offer sent to "+t.u,closeM)));
    r.appendChild(btn("pill g","Cancel",closeM));s.appendChild(r)})}
function delOffer(o){modal(s=>{s.appendChild(el("h2","","Remove this offer?"));
  const act=o.status==="pending"?(o.dir==="out"?"This withdraws your offer and removes it from your list.":"This declines the offer and removes it from your list."):(o.status==="accepted"?"This cancels the trade and removes it from your list. A cancelled trade counts on your profile.":"It will be removed from your list.");
  s.appendChild(el("p","mut",act));
  const r=el("div","row");r.append(btn("pill","Remove",()=>offA(o.id,"remove",{},"Offer removed",closeM)),btn("pill g","Keep it",closeM));s.appendChild(r)})}
function offers(m){
  m.appendChild(el("h2","","Offers"));
  const list=(S.offers||[]);
  if(!list.length){m.appendChild(el("div","card","No offers yet. Browse Discover and offer a trade."));return}
  list.forEach(o=>{
    const c=el("div","card");const h=el("div","hd");h.appendChild(el("div","av",o.theirE));
    const w=el("div");w.appendChild(el("b","",o.who));w.appendChild(el("div","mut",o.dir==="in"?"Offered you a trade":"You sent an offer"));w.appendChild(locLine(P(o.who)));if(o.dir==="out"&&ME().loc.label)w.appendChild(el("div","mut","Sent from 📍 "+ME().loc.label));w.appendChild(trustBtn(o.who));h.appendChild(w);
    const tg=el("span","tag "+o.status,o.status==="done"?"completed":o.status);tg.style.marginLeft="auto";h.appendChild(tg);c.appendChild(h);
    c.appendChild(pathRow([o.myE+" "+o.myItem,"⇄",o.theirE+" "+o.theirItem]));
    c.appendChild(el("p","mut","“"+o.msg+"”"));
    if(o.meet)c.appendChild(el("div","mut loc","📅 "+o.meet.place+" · "+o.meet.when+" · "+o.meet.status));
    if(o.status==="accepted"&&o.myDone)c.appendChild(el("p","dsc","You marked the swap as done. Waiting for "+o.who+" to confirm."));
    if(o.status==="accepted"&&o.theirDone&&!o.myDone)c.appendChild(el("p","dsc",o.who+" marked the swap as done. Confirm when you have the item."));
    const r=el("div","row");
    if(o.status==="pending"&&o.dir==="in"){r.appendChild(btn("pill ok","Accept",()=>offA(o.id,"accept",{},"Trade accepted. Arrange a meetup next.")));r.appendChild(btn("pill g","Decline",()=>offA(o.id,"decline",{},"Offer declined")))}
    if(o.status==="accepted"){r.appendChild(btn("pill","Message & meetup",()=>room(o.id)));if(!o.myDone)r.appendChild(btn("pill g","Complete trade",()=>complete(o)))}
    if(o.status==="done"){r.appendChild(btn("pill g","Messages",()=>room(o.id)));if(o.canReview)r.appendChild(btn("pill ok","Rate this trade",()=>rateModal(o,false)))}
    if(o.dir==="out"&&o.status==="pending")r.appendChild(btn("pill g","Cancel offer",()=>offA(o.id,"withdraw",{},"Offer cancelled")));
    if(o.status==="accepted")r.appendChild(btn("pill g","Cancel trade",()=>offA(o.id,"cancel",{},"Trade cancelled. Your item is still yours.")));
    r.appendChild(btn("pill g","Remove",()=>delOffer(o)));r.appendChild(btn("pill g","Report",()=>reportModal(o.who,o.theirItem)));c.appendChild(r);m.appendChild(c)})}
function complete(o){
  modal(s=>{s.appendChild(el("h2","","Before you swap"));s.appendChild(el("p","mut","Tick each one to finish the trade. "+o.who+" confirms on their side too."));
    const p=P(o.who);if(p.place)s.appendChild(el("p","mut","They are in "+p.place+(p.km!=null?", about "+p.km.toFixed(1)+" km away":"")+". Pick a public place that suits you both."));
    if(o.meet)s.appendChild(el("p","dsc","📅 Meetup: "+o.meet.place+" · "+o.meet.when+(o.meet.status==="confirmed"?" (confirmed)":" (not confirmed yet)")));else s.appendChild(btn("pill g","Arrange meetup first",()=>room(o.id)));
    const ck=[];["We will meet in a public place","I will check the item first","We both agree it is a fair swap"].forEach(t=>{const l=el("label");const i=el("input");i.type="checkbox";i.onchange=()=>{fin.disabled=!ck.every(x=>x.checked)};ck.push(i);l.append(i,document.createTextNode(t));s.appendChild(l)});
    const r=el("div","row");r.style.marginTop="12px";
    const fin=btn("pill ok","Trade done",()=>offA(o.id,"complete",{},null,()=>{const o2=findOffer(o.id);
      if(o2&&o2.status==="done"){closeM();toast("Chain moved up: "+o.theirItem);tab=1;render();rateModal(o2,true)}
      else{closeM();toast("Marked as done. Waiting for "+o.who+" to confirm.")}}));fin.disabled=true;
    r.append(fin,btn("pill g","Not yet",closeM),btn("pill g","Cancel trade",()=>offA(o.id,"cancel",{},"Trade cancelled. Your item is still yours.",closeM)));s.appendChild(r)})}
const PLACES=["Cafe","Shopping mall","Library","Busy park","Restaurant","Other public place"];
function room(id,bot,keep){
  const o=findOffer(id);if(!o)return;
  // keep what the user is typing when the chat refreshes
  const old=$("chatIn"),oldVal=old?old.value:"",hadFocus=old&&document.activeElement===old;
  if(keep&&curRoom!==id)return;
  modal(s=>{
    s.appendChild(el("h2","","Trade with "+o.who));const trb=trustBtn(o.who,()=>room(id));trb.style.marginBottom="8px";s.appendChild(trb);
    s.appendChild(locLine(P(o.who)));
    s.appendChild(el("p","mut",o.myE+" "+o.myItem+" ⇄ "+o.theirE+" "+o.theirItem));
    if(o.myRestricted)s.appendChild(el("p","dsc","⚠️ Restricted item: trade in person, in a busy public place, in daylight."));
    if(o.status==="accepted"){
      s.appendChild(el("b","","Meetup"));
      if(o.meet){const mp=el("p","dsc","📅 "+o.meet.place+" · "+o.meet.when);const tg=el("span","tag "+o.meet.status,o.meet.status);tg.style.marginLeft="8px";mp.appendChild(tg);s.appendChild(mp);
        if(o.meet.status==="proposed"&&!o.meet.mine)s.appendChild(btn("pill ok","Confirm this meetup",()=>offA(id,"confirmMeet",{},"Meetup confirmed")))}
      else s.appendChild(el("p","mut","No meetup yet. Pick a busy public place, in daylight if you can."));
      const pr=el("div","row");pr.style.marginTop="6px";
      const ps=el("select");PLACES.forEach(x=>ps.appendChild(new Option(x,x)));ps.setAttribute("aria-label","Type of place");
      const pn=el("input","f");pn.placeholder="Name or address of the place";pn.maxLength=80;pn.setAttribute("aria-label","Place name");
      pr.append(ps,pn);s.appendChild(pr);
      const wr=el("div","row");wr.style.marginTop="8px";
      const dt=el("input");dt.type="datetime-local";dt.setAttribute("aria-label","Date and time");
      wr.append(dt,btn("pill",o.meet?"Propose a new time":"Propose meetup",()=>{
        if(!pn.value.trim()||!dt.value){toast("Add the place and the time");return}
        const w=new Date(dt.value).toLocaleString([],{weekday:"short",day:"numeric",month:"short",hour:"2-digit",minute:"2-digit"});
        offA(id,"meet",{place:ps.value+": "+pn.value.trim(),when:w},"Meetup proposed")}));
      s.appendChild(wr)}
    const mh=el("b","","Messages");mh.style.cssText="display:block;margin-top:16px";s.appendChild(mh);
    const box=el("div");box.style.cssText="max-height:180px;overflow:auto;margin:8px 0;display:flex;flex-direction:column;gap:6px";
    if(!o.chat.length)box.appendChild(el("p","mut","Say hello and agree on the details."));
    o.chat.forEach(m=>{const b=el("div","",m.x);b.style.cssText="padding:8px 12px;border-radius:14px;max-width:85%;font-size:.9rem;overflow-wrap:anywhere;"+(m.f==="me"?"align-self:flex-end;background:var(--red);color:#fff":"align-self:flex-start;background:var(--bg)");box.appendChild(b)});
    s.appendChild(box);
    const mr=el("div","row");const mi=el("input","f");mi.id="chatIn";mi.placeholder="Write a message";mi.maxLength=200;mi.setAttribute("aria-label","Message");mi.value=oldVal;
    const send=()=>{const v=mi.value.trim();if(!v)return;mi.value="";offA(id,"message",{text:v})};
    mi.onkeydown=e=>{if(e.key==="Enter")send()};mr.append(mi,btn("pill","Send",send));s.appendChild(mr);
    const ch=el("b","","Share a contact (optional)");ch.style.cssText="display:block;margin-top:16px";s.appendChild(ch);
    s.appendChild(el("p","mut","Chatting here works without it. Only share a phone or WhatsApp if you are comfortable, and only with this trader."));
    const cr=el("div","row");const ci=el("input","f");ci.placeholder="WhatsApp or phone";ci.maxLength=30;ci.setAttribute("aria-label","Contact to share");
    cr.append(ci,btn("pill g","Share",()=>{const v=ci.value.trim();if(!v){toast("Type a contact first");return}offA(id,"message",{text:"My contact: "+v},"Contact shared with "+o.who)}));s.appendChild(cr);
    const dn=el("div","row");dn.style.marginTop="12px";dn.append(btn("pill g","Close",closeM));s.appendChild(dn);
    box.scrollTop=box.scrollHeight;
    if(bot)s.scrollTop=s.scrollHeight;
    if(hadFocus)mi.focus()});
  curRoom=id}

/* ---------- My chain ---------- */
function delListing(){const cu=cur();const k=dIdx();modal(s=>{s.appendChild(el("h2","","Delete "+cu.item+"?"));s.appendChild(el("p","dsc","Use this only for a listing you made by mistake. If you like this item and want to keep it, use Pause trading, or Keep this item in your chain."));
  s.appendChild(el("p","mut",k>0?"This removes your posted item and takes your chain back one step. Open offers for it are closed.":"This removes your posted item and your whole chain. Open offers for it are closed. You can start a new chain any time."));
  const r=el("div","row");r.append(btn("pill","Delete listing",()=>doA("delete",{},"Listing deleted",closeM)),btn("pill g","Keep it",closeM));s.appendChild(r)})}
function newItemModal(){const cu=cur();if(!cu)return;const st={photo:""};
  modal(s=>{s.appendChild(el("h2","","Update your listing"));
    s.appendChild(el("p","mut","You now have "+cu.e+" "+cu.item+". Add your own photo and description so traders see the item you actually hold."));
    const cs=catSel();cs.value=cu.cat||"Other";s.appendChild(cs);const ds=descBox();ds.value=cu.desc||"";s.appendChild(ds);s.appendChild(pf(st));
    const wi=el("input");wi.placeholder="What are you looking for next?";wi.maxLength=60;wi.style.cssText="width:100%;margin-top:8px";wi.setAttribute("aria-label","Looking for next");s.appendChild(wi);
    const r=el("div","row");r.style.marginTop="12px";
    r.append(btn("pill","Save listing",()=>gate(cu.item,ds.value.trim()+" "+wi.value.trim(),ok=>doA("edit",{cat:cs.value,desc:ds.value.trim(),photo:st.photo,want:wi.value.trim(),restrictedOk:ok},"Listing updated",closeM))),btn("pill g","Later",closeM));s.appendChild(r)})}
function editModal(){const cu=cur();const o={photo:cu.photo||""};
  modal(s=>{s.appendChild(el("h2","","Details for "+cu.item));const cs=catSel();cs.value=cu.cat||"Other";s.appendChild(cs);const ds=descBox();ds.value=cu.desc||"";s.appendChild(ds);s.appendChild(pf(o));
    const r=el("div","row");r.style.marginTop="12px";r.append(btn("pill","Save",()=>gate(cu.item,ds.value.trim(),ok=>doA("edit",{cat:cs.value,desc:ds.value.trim(),photo:o.photo,restrictedOk:ok},"Saved",closeM))),btn("pill g","Cancel",closeM));s.appendChild(r)})}
function withdraw(){
  if(!ME().listed){doA("resume",{},"Trading resumed");return}
  modal(s=>{s.appendChild(el("h2","","Pause trading for "+cur().item+"?"));s.appendChild(el("p","mut","It will be hidden from Discover and open offers will be closed. You can resume trading any time."));
    const r=el("div","row");r.append(btn("pill","Pause trading",()=>doA("pause",{},"Trading paused",closeM)),btn("pill g","Cancel",closeM));s.appendChild(r)})}
function keepModal(k){const x=ME().chain[k];
  modal(s=>{s.appendChild(el("h2","","Keep "+x.item+"?"));
    s.appendChild(el("p","mut","This finishes your chain with "+x.item+". Your listing is hidden and open offers are closed."));
    const r=el("div","row");r.append(btn("pill ok","Keep it",()=>doA("keep",{index:k},"Deal done. You kept "+x.item,closeM)),btn("pill g","Cancel",closeM));s.appendChild(r)})}
function emojiSel(){const em=el("select");em.appendChild(new Option("✨ Auto icon","",true,true));EM.forEach(x=>em.appendChild(new Option(x,x)));em.title="Auto picks an icon from the category";em.setAttribute("aria-label","Icon");return em}
function myChain(m){
  const me=ME();
  if(!me.chain.length){
    const c=el("div","card");c.appendChild(el("h2","","Start your chain"));c.appendChild(el("p","mut","What is the small thing you are starting from?"));
    const r=el("div","row");const it=el("input","f");it.placeholder="e.g. a red paper clip";it.maxLength=60;it.setAttribute("aria-label","Starting item");
    const em=emojiSel();r.append(em,it);c.appendChild(r);
    const g=el("input","f");g.placeholder="Your goal, e.g. a bike";g.maxLength=60;g.style.cssText="width:100%;margin-top:8px";g.setAttribute("aria-label","Goal item");c.appendChild(g);
    const cs=catSel(),ds=descBox(),ph={photo:""};c.append(cs,ds,pf(ph));c.appendChild(el("p","mut","No adult items, firearms, drugs or illegal goods. Display and collectible blades need a confirmation."));
    const lo=el("input","f");lo.placeholder="Where is the item? Area or city";lo.maxLength=60;lo.value=me.loc.label;lo.setAttribute("aria-label","Item location");lo.style.cssText="width:100%;margin-top:8px";c.appendChild(lo);
    const gob=btn("pill","Start trading",()=>{if(!it.value.trim()){toast("Add your starting item");return}
      gate(it.value.trim()+" "+g.value.trim(),ds.value.trim(),ok=>doA("start",{item:it.value.trim(),e:em.value,goal:g.value.trim(),cat:cs.value,desc:ds.value.trim(),photo:ph.photo,restrictedOk:ok,loc:lo.value.trim()},"Your chain has started!"))});
    gob.style.marginTop="12px";c.appendChild(gob);m.appendChild(c);return}

  // Add a new item (top)
  const acc=el("div","card");acc.appendChild(el("h2","","Add a new item to trade"));acc.appendChild(el("p","mut",me.done!=null?"Your chain is finished. Add a new item to start a new chain.":"Got something new, or swapped outside clipup? Add it here and it becomes your listing. Trades you finish inside clipup are added for you."));
  const ac=el("div");ac.style.display="none";acc.appendChild(btn("pill","➕ Add a new item",()=>{ac.style.display=ac.style.display==="none"?"":"none"}));
  const em=emojiSel();const it=el("input","f");it.placeholder="Name of the item (e.g. camp stove)";it.maxLength=60;it.setAttribute("aria-label","Item");
  const who=el("input","f");who.placeholder="From whom? (optional)";who.maxLength=40;who.setAttribute("aria-label","From whom");
  const lk=el("input","f");lk.placeholder="Link to your TikTok, Instagram or YouTube (optional)";lk.setAttribute("aria-label","Video link");
  const r2=el("div","row");r2.append(em,it);ac.appendChild(r2);const cs2=catSel(),ds2=descBox(),ph2={photo:""};ac.append(cs2,ds2,pf(ph2));
  const dt=document.createElement("details");dt.style.marginTop="10px";const sm=document.createElement("summary");sm.textContent="More details (optional): who you traded with, link to your video";sm.style.cursor="pointer";dt.appendChild(sm);who.style.cssText="width:100%;margin-top:8px";lk.style.cssText="width:100%;margin-top:8px";dt.append(who,lk);ac.appendChild(dt);
  const add=btn("pill","Add item",()=>{if(!it.value.trim()){toast("Add the item you got");return}
    gate(it.value.trim(),ds2.value.trim(),ok=>doA("add",{item:it.value.trim(),e:em.value,who:who.value.trim(),link:lk.value.trim(),cat:cs2.value,desc:ds2.value.trim(),photo:ph2.photo,restrictedOk:ok},"Item added"))});
  add.style.marginTop="10px";ac.appendChild(add);acc.appendChild(ac);m.appendChild(acc);

  // Current item
  const c=el("div","card");const h=el("div","hd");h.appendChild(el("div","av","🙂"));const w=el("div");w.appendChild(el("b","","you"));w.appendChild(el("div","mut","Trade "+(me.chain.length-1)+(me.goal?" · Goal: "+me.goal:"")));h.appendChild(w);c.appendChild(h);const mtb=trustBtn("you");mtb.style.margin="6px 0 0";c.appendChild(mtb);
  const cu=cur();
  const hv=el("div","have");hv.appendChild(el("div","e",cu.e));const d=el("div");d.appendChild(el("span","mut","You have now"));d.appendChild(el("b","",cu.item));hv.appendChild(d);c.appendChild(hv);
  if(cu.photo){const im=el("img","ph");im.src=cu.photo;im.alt=cu.item;c.appendChild(im)}
  if(cu.desc)c.appendChild(el("p","dsc",cu.desc));if(!cu.photo&&!cu.desc)c.appendChild(el("p","mut","Add a photo and description so traders know exactly what you have."));
  if(cu.cat)c.appendChild(el("span","tag",cu.cat));if(cu.restricted)c.appendChild(el("span","tag warn","⚠️ Restricted · collectible, in-person only"));
  c.appendChild(el("div","mut loc","📍 "+(me.loc.label?"Shared from "+me.loc.label:"No location set yet")));
  const eb=btn("pill g","Edit photo & details",editModal);eb.style.cssText="margin:10px 8px 0 0";c.appendChild(eb);const lb2=btn("pill g",me.loc.label?"Change location":"Set location",locModal);lb2.style.cssText="margin:10px 0 0 0";c.appendChild(lb2);
  if(me.done==null){const r=el("div","row");r.style.marginTop="10px";const wi=el("input","f");wi.placeholder="What are you looking for?";wi.value=me.want;wi.maxLength=60;wi.setAttribute("aria-label","Looking for");
    wi.onchange=()=>{const v=wi.value.trim();const bn=banned(v);if(bn){toast(bn);wi.value=me.want;return}doA("want",{want:v},"Updated")};r.appendChild(wi);c.appendChild(r)}
  if(me.done!=null){const bn=el("p","dsc","🎉 Deal done! You kept this item and finished your chain here.");bn.style.fontWeight="800";c.appendChild(bn)}
  else{const wb=btn(me.listed?"pill g":"pill ok",me.listed?"Pause trading":"Resume trading",withdraw);wb.style.cssText="margin:10px 8px 0 0";c.appendChild(wb);
    const dl=btn("pill g","Delete my listing",delListing);dl.style.marginTop="10px";c.appendChild(dl);
    c.appendChild(el("p","mut","Pause trading hides your item for now. Keep this item (in your chain below) ends your chain there. Delete my listing is only for a listing you made by mistake."))}
  c.appendChild(el("p","mut",me.done!=null?"Your deal is done and your chain is finished.":(me.listed?"Your item is on Discover. You can have one item listed at a time, and it moves up when you trade.":"Trading is paused. Your item is hidden from Discover and offers are paused.")));
  m.appendChild(c);

  // The chain
  const sc=el("div","card");sc.appendChild(el("h2","","Your chain"));
  me.chain.forEach((x,k)=>{const s=el("div","step");if(x.photo){const t=el("img","thumb");t.src=x.photo;t.alt=x.item;s.appendChild(t)}else s.appendChild(el("div","e",x.e));const dd=el("div");dd.appendChild(el("b","",x.item));if(x.desc)dd.appendChild(el("div","dsc",x.desc));
    dd.appendChild(el("div","mut",k===0?"Starting item":(x.who?"Traded with "+x.who:"Swap "+k)));
    if(safeUrl(x.link)){const a=el("a","","▶ Watch this trade");a.href=x.link;a.target="_blank";a.rel="noopener noreferrer";dd.appendChild(a)}
    if(me.done!=null&&k>me.done)s.style.opacity=".45";
    if(me.done===k)dd.appendChild(el("span","tag","Kept ✓"));
    else if(k===me.chain.length-1&&me.done==null){const kb=btn("pill g","Keep this item",()=>keepModal(k));kb.style.cssText="padding:5px 12px;font-size:.8rem;margin-top:6px";dd.appendChild(kb)}
    s.appendChild(dd);sc.appendChild(s)});
  m.appendChild(sc);

  // Share card
  const chainUpTo=me.chain.slice(0,dIdx()+1);
  const sh=el("div","share");sh.appendChild(el("b","","📎 my trade-up chain"));
  sh.appendChild(el("div","p",chainUpTo.map(x=>x.e).join(" → ")));
  sh.appendChild(el("div","",(chainUpTo.length-1)+" trades"+(me.goal?" · heading for "+me.goal:"")));
  const ft=el("div","mut","clipup");ft.style.color="rgba(255,255,255,.85)";sh.appendChild(ft);
  m.appendChild(sh);
  const cp=btn("pill g","Copy caption",async()=>{const t="My red paper clip chain: "+chainUpTo.map(x=>x.item).join(" → ")+(me.goal?" | Goal: "+me.goal:"")+" #redpaperclip";
    try{await navigator.clipboard.writeText(t);toast("Caption copied")}catch(e){toast("Copy not available here. Screenshot the card instead.")}});cp.style.marginTop="10px";m.appendChild(cp)}

/* ---------- page ---------- */
function updateBadge(){
  if(!S.signedIn)return;
  const n=S.offers.filter(o=>(o.status==="pending"&&o.dir==="in")||(o.status==="accepted"&&!o.myDone)).length;
  const nb=$("n2");nb.textContent="Offers";if(n)nb.appendChild(el("span","bd",n))}
function render(){
  const m=$("m");m.textContent="";
  $("nav").hidden=!S.signedIn;$("meBtn").hidden=!S.signedIn;
  if(S.loading){m.appendChild(el("p","mut","Loading…"));return}
  if(!S.signedIn){closeM();auth(m);return}
  [0,1,2].forEach(i=>$("n"+i).classList.toggle("on",tab===i));
  updateBadge();
  [discover,myChain,offers][tab](m)}
[0,1,2].forEach(i=>$("n"+i).onclick=()=>{tab=i;render();scrollTo(0,0);api("/api/state").then(j=>{if(tab===i)setState(j)}).catch(()=>{})});
$("meBtn").onclick=()=>profileModal("you");
document.addEventListener("visibilitychange",()=>{if(!document.hidden)poll()});
api("/api/state").then(j=>setState(j)).catch(e=>{render();toast(e.message)});
render();
