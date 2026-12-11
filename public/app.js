/* clipup page: everything is saved on the Play server through /api */
"use strict";
const $=id=>document.getElementById(id);
const el=(t,c,x)=>{const e=document.createElement(t);if(c)e.className=c;if(x!==undefined)e.textContent=x;return e};
const CATS=["All","Tech","Home","Fun","Outdoors","Fashion","Books","Music","Sports","Toys & games","Art & crafts","Vehicles","Tools","Food & drink","Experiences & services","Other"];
const MIN_PW=8;

let S={signedIn:false,loading:true},lastJson="",tab=0,cat="All",q="",curRoom=null,authMode="signin";
const ME=()=>S.me;
const dIdx=()=>S.me.curIdx;
const cur=()=>S.me.chain[S.me.curIdx];
const P=u=>{const n=(u==="you"?S.me.name:u);return (S.profiles&&S.profiles[n])||{n:n,m:0,t:0,c:0,r:0,rc:0,v:false,rv:[],place:"",me:false}};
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
let busy=false;
function go(path,body,msg,after){
  if(busy)return Promise.resolve(null);busy=true;document.body.classList.add("busy");
  return api(path,body||{}).then(j=>{setState(j);if(msg)toast(msg);if(after)after(j);return j}).catch(e=>{toast(e.message);return null})
    .finally(()=>{busy=false;document.body.classList.remove("busy")})}
const doA=(a,b,msg,after)=>go("/api/do/"+a,b,msg,after);
const offA=(id,a,b,msg,after)=>go("/api/offers/"+encodeURIComponent(id)+"/"+a,b,msg,after);
const admA=(a,b,msg,after)=>go("/api/admin/"+a,b,msg,after);

function setState(j,fromPoll){
  const js=JSON.stringify(j);if(js===lastJson)return;
  if(S.signedIn&&j.signedIn&&S.me&&j.me&&S.me.name===j.me.name)notifyChanges(S,j);
  S=j;lastJson=js;
  if(fromPoll){
    updateBadge();
    if(curRoom&&findOffer(curRoom))room(curRoom,true,true);
    const a=document.activeElement;const typing=a&&$("m").contains(a)&&/INPUT|TEXTAREA|SELECT/.test(a.tagName);
    if((tab===2||tab===3)&&!typing)render();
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
setInterval(poll,4000);

/* ---------- small helpers ---------- */
function toast(m){const t=$("toast");t.textContent=m;t.classList.add("on");clearTimeout(toast.h);toast.h=setTimeout(()=>t.classList.remove("on"),3200)}
const safeUrl=u=>/^https?:\/\//i.test(u||"");
function modal(build){curRoom=null;const s=$("sh");s.textContent="";build(s);$("md").classList.add("open");s.scrollTop=0}
const closeM=()=>{curRoom=null;$("md").classList.remove("open")};
$("md").onclick=e=>{if(e.target.id==="md")closeM()};
document.addEventListener("keydown",e=>{if(e.key==="Escape")closeM()});
function btn(c,t,f){const b=el("button",c,t);b.type="button";b.onclick=f;return b}
function row(...kids){const r=el("div","row");r.style.marginTop="12px";r.append(...kids);return r}
function field(type,ph,label,max){const i=el("input");i.type=type;i.placeholder=ph;i.setAttribute("aria-label",label||ph);if(max)i.maxLength=max;i.style.cssText="width:100%;margin-top:8px";return i}
/** A round avatar with the member's initial, coloured from their name. */
function av(name,big){const a=el("div","av"+(big?" big":""),(name||"?").replace(/[^a-z0-9]/gi,"").charAt(0).toUpperCase()||"?");
  let h=0;for(const ch of name||"")h=(h*31+ch.charCodeAt(0))%360;a.style.background="hsl("+h+" 70% 45%)";a.style.color="#fff";return a}
function img(src,alt,cls){const i=el("img",cls);i.src=src;i.alt=alt||"";i.loading="lazy";return i}
function thumbRow(urls){const p=el("div","path");urls.forEach(u=>{const s=el("span");if(u)s.appendChild(img(u,"","mini"));else s.textContent="•";p.appendChild(s)});return p}
function readPhoto(f,cb){
  if(!/^image\//.test(f.type)){toast("Pick a photo (JPG or PNG)");return}
  const r=new FileReader();r.onload=()=>{const im=new Image();im.onload=()=>{const k=Math.min(1,1024/Math.max(im.width,im.height));const c=document.createElement("canvas");c.width=Math.round(im.width*k);c.height=Math.round(im.height*k);c.getContext("2d").drawImage(im,0,0,c.width,c.height);
    let qy=.82,d=c.toDataURL("image/jpeg",qy);while(d.length>900000&&qy>.4){qy-=.1;d=c.toDataURL("image/jpeg",qy)}cb(d)};im.onerror=()=>toast("Could not read that image");im.src=r.result};r.readAsDataURL(f)}
/** Photo picker. o.photo holds the chosen photo (a data URL, or the current /photos/ address). */
function pf(o,required){const w=el("label","pick");const pv=el("img");pv.alt="Item photo";pv.hidden=!o.photo;if(o.photo)pv.src=o.photo;
  const t=el("span","",o.photo?"Change photo":(required?"📷 Add a photo (required)":"📷 Add a photo"));
  const i=el("input");i.type="file";i.accept="image/*";i.hidden=true;
  i.onchange=()=>{if(i.files[0])readPhoto(i.files[0],d=>{o.photo=d;pv.src=d;pv.hidden=false;t.textContent="Change photo"})};
  w.append(pv,t,i);return w}
function catSel(v){const s=el("select");CATS.slice(1).forEach(x=>s.appendChild(new Option(x,x)));s.value=v||"Other";s.setAttribute("aria-label","Category");s.style.cssText="width:100%;margin-top:8px";return s}
function descBox(){const t=el("textarea");t.placeholder="Describe it: condition, size, anything a trader should know";t.maxLength=300;t.setAttribute("aria-label","Description");return t}
function locLine(p){const near=p.km!=null&&p.km<=5;return el("div","mut loc"+(near?" near":""),"📍 "+(p.place||"Location not shared")+(p.km!=null?" · "+(p.km<1?"under 1 km":p.km.toFixed(1)+" km")+" away · "+p.dir:""))}
function ago(t){const s=(Date.now()-t)/1000;if(s<90)return "just now";if(s<3600)return Math.round(s/60)+" min ago";if(s<86400)return Math.round(s/3600)+" h ago";return Math.round(s/86400)+" d ago"}

/* ---------- links from emails: #reset=..., #verify=..., #offers ---------- */
function handleHash(){
  const h=location.hash.slice(1);if(!h)return;
  const [k,v]=h.split("=");
  if(k==="reset"&&v){history.replaceState(null,"",location.pathname);resetModal(v)}
  else if(k==="verify"&&v){history.replaceState(null,"",location.pathname);
    api("/api/verify-email",{token:v}).then(j=>{toast(j.message);return api("/api/state").then(x=>setState(x))}).catch(e=>toast(e.message))}
  else if(k==="offers"){history.replaceState(null,"",location.pathname);tab=2}}
function resetModal(token){
  modal(s=>{s.appendChild(el("h2","","Choose a new password"));
    const p1=field("password","New password ("+MIN_PW+"+ characters)","New password");p1.autocomplete="new-password";
    const p2=field("password","Type it again","Repeat password");p2.autocomplete="new-password";s.append(p1,p2);
    s.appendChild(row(btn("pill","Save password",()=>{if(p1.value.length<MIN_PW){toast("Use at least "+MIN_PW+" characters");return}if(p1.value!==p2.value){toast("The two passwords don't match");return}
      api("/api/reset",{token:token,password:p1.value}).then(j=>{closeM();authMode="signin";setState({signedIn:false});toast(j.message)}).catch(e=>toast(e.message))}),btn("pill g","Cancel",closeM)))})}

/* ---------- sign in ---------- */
function auth(m){
  const c=el("div","card auth");c.appendChild(el("div","big","📎"));
  const title={signin:"Welcome back",signup:"Join clipup",forgot:"Forgot your password?"}[authMode];
  c.appendChild(el("h2","",title));
  c.appendChild(el("p","mut",authMode==="forgot"?"Enter your username or email. We'll send you a link to choose a new password."
    :"Trade a red paper clip up to something big, one swap at a time, with people near you."));
  const n=field("text",authMode==="signup"?"Username":"Username or email","Username");n.autocomplete="username";n.maxLength=authMode==="signup"?20:120;
  const e=field("email","Email","Email");e.autocomplete="email";e.maxLength=120;
  const p=field("password",authMode==="signup"?"Password ("+MIN_PW+"+ characters)":"Password","Password");p.autocomplete=authMode==="signup"?"new-password":"current-password";
  c.appendChild(n);if(authMode==="signup")c.appendChild(e);if(authMode!=="forgot")c.appendChild(p);
  const submit=()=>{
    if(authMode==="forgot"){if(!n.value.trim()){toast("Enter your username or email");return}
      api("/api/forgot",{who:n.value.trim()}).then(j=>{authMode="signin";render();toast(j.message)}).catch(x=>toast(x.message));return}
    if(!n.value.trim()||!p.value){toast("Fill in all the fields");return}
    const body={name:n.value.trim(),password:p.value};if(authMode==="signup")body.email=e.value.trim();
    api(authMode==="signup"?"/api/signup":"/api/login",body).then(j=>{tab=authMode==="signup"?1:0;setState(j);
      toast(authMode==="signup"?"Welcome to clipup, "+j.me.name+"! Check your email to confirm it.":"Welcome back, "+j.me.name)}).catch(x=>toast(x.message))};
  [n,e,p].forEach(x=>x.onkeydown=ev=>{if(ev.key==="Enter")submit()});
  const main=btn("pill",{signin:"Sign in",signup:"Create account",forgot:"Send reset link"}[authMode],submit);main.style.width="100%";main.style.marginTop="14px";c.appendChild(main);
  const links=el("div","links");
  if(authMode==="signin"){links.append(btn("lnk","Create an account",()=>{authMode="signup";render()}),btn("lnk","Forgot password?",()=>{authMode="forgot";render()}))}
  else links.append(btn("lnk","Back to sign in",()=>{authMode="signin";render()}));
  c.appendChild(links);
  if(authMode==="signup")c.appendChild(el("p","mut","Usernames: 3 to 20 letters, numbers, dots or underscores. Your email is never shown to other members."));
  m.appendChild(c);setTimeout(()=>n.focus(),0)}

/* ---------- location ---------- */
function locModal(){
  modal(s=>{s.appendChild(el("h2","","Where are you?"));
    s.appendChild(el("p","mut","Add your area or city. Traders see only this name and a rough distance, never your address."));
    const i=field("text","Area or city","Your area or city",60);i.value=ME().loc.label;s.appendChild(i);
    const fin=(lat,lng)=>{const v=i.value.trim()||(lat!=null?"Current location":"");if(!v){toast("Type your area first");return}
      const body={label:v};if(lat!=null){body.lat=lat;body.lng=lng}doA("location",body,"Location set",closeM)};
    s.appendChild(row(btn("pill","Save",()=>fin(null,null)),btn("pill g","Use my current location",()=>{if(!navigator.geolocation){toast("Location is not available here. Type your area instead.");return}navigator.geolocation.getCurrentPosition(p=>fin(p.coords.latitude,p.coords.longitude),()=>toast("Could not get your location. Type your area instead."),{timeout:8000})}),btn("pill g","Cancel",closeM)));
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
    const go2=btn("pill","Confirm and continue",()=>{closeM();ok(true)});go2.disabled=true;
    s.appendChild(row(go2,btn("pill g","Cancel",closeM)))})}
function rulesModal(){modal(s=>{s.appendChild(el("h2","","What can be traded"));
  const add=(h,t)=>{const b=el("b","",h);b.style.cssText="display:block;margin-top:10px";s.appendChild(b);s.appendChild(el("p","mut",t))};
  add("Not allowed","Sexual or adult items. Firearms, ammunition and explosives. Illegal drugs. Stolen, fake or counterfeit goods. Weapons made to hurt people.");
  add("Allowed with a confirmation","Display and collectible swords, katanas, daggers, antique blades and replicas. You confirm it is a collectible, that you may legally own and trade it, and that you will trade only in person in a busy public place. Everyday knives and working blades are not allowed.");
  add("Everything else","Items, services and experiences are all fine. Every listing needs a real photo. If something looks wrong, tap Report.");
  add("Local laws","Laws differ by country and region. You are responsible for following the rules where you live.");
  s.appendChild(row(btn("pill","Got it",closeM)))})}
function reportModal(u,item){
  modal(s=>{s.appendChild(el("h2","","Report this listing"));s.appendChild(el("p","mut",u+" · "+item));
    const sel=el("select");["Sexual or adult item","Weapon or dangerous item","Illegal or stolen goods","Scam or fake item","Photo doesn't match","Rude or unsafe behaviour","Something else"].forEach(x=>sel.appendChild(new Option(x,x)));sel.setAttribute("aria-label","Reason");sel.style.width="100%";s.appendChild(sel);
    const nt=descBox();nt.placeholder="Anything else we should know? (optional)";s.appendChild(nt);
    s.appendChild(row(btn("pill","Send report",()=>doA("report",{u:u,item:item,reason:sel.value,note:nt.value.trim()},"Report sent to the admins. This listing is now hidden for you.",closeM)),btn("pill g","Cancel",closeM)))})}

/* ---------- Discover ---------- */
function verifyBanner(m){
  if(ME().emailVerified)return;
  const c=el("div","card note");c.appendChild(el("b","","Confirm your email"));
  c.appendChild(el("div","mut","We sent a link to "+ME().email+". Confirmed members get a ✅ on their profile and can get offer alerts."));
  c.appendChild(row(btn("pill g","Send the link again",()=>doA("resendVerify",{},"Sent. Check your inbox (and spam folder).")),btn("pill g","Change email",()=>emailModal())));
  m.appendChild(c)}
function discover(m){
  verifyBanner(m);
  m.appendChild(el("h2","","What people have, and what they want"));
  const lc=el("div","card");lc.style.cssText="display:flex;gap:10px;align-items:center;flex-wrap:wrap";
  const lt=el("div");lt.style.flex="1 1 160px";const L=ME().loc.label;
  lt.appendChild(el("b","",L?"📍 "+L:"📍 Set your location"));
  lt.appendChild(el("div","mut",L?"The nearest items come first. Others see only your area name and a rough distance.":"Set it and the nearest items show first, with how far each one is."));
  lc.appendChild(lt);lc.appendChild(btn("pill g",L?"Change":"Set location",locModal));
  m.appendChild(lc);const rl=btn("pill g","Trading rules",rulesModal);rl.style.cssText="margin:0 0 12px;padding:6px 14px;font-size:.85rem";m.appendChild(rl);
  const f=el("input","f");f.type="search";f.placeholder="Search items";f.value=q;f.setAttribute("aria-label","Search items");f.style.width="100%";f.style.marginBottom="10px";
  f.oninput=()=>{q=f.value;list()};m.appendChild(f);
  const ch=el("div","chips");CATS.forEach(c=>ch.appendChild(btn(c===cat?"on":"",c,()=>{cat=c;render()})));m.appendChild(ch);
  const box=el("div");m.appendChild(box);
  function card(t,mine){
    const c=el("div","card");const h=el("div","hd");const name=mine?ME().name:t.u;h.appendChild(av(name));
    const w=el("div");w.appendChild(el("b","",mine?"you":t.u));const it0=mine?cur():t;
    w.appendChild(el("div","mut",(mine?"Your listing":"Trade "+t.steps)+" · "+it0.cat));h.appendChild(w);c.appendChild(h);
    if(!mine){const trw=el("div");trw.style.margin="4px 0 4px 52px";trw.appendChild(trustBtn(t.u));c.appendChild(trw)}
    if(it0.photo)c.appendChild(img(it0.photo,it0.item,"ph"));
    const hv=el("div","have");const d=el("div");d.appendChild(el("span","mut","Has"));d.appendChild(el("b","",it0.item));d.appendChild(el("span","mut","Looking for: "+(mine?(ME().want||"Open to offers"):t.want)));hv.appendChild(d);c.appendChild(hv);
    if(it0.desc)c.appendChild(el("p","dsc",it0.desc));
    if(it0.restricted)c.appendChild(el("span","tag warn","⚠️ Restricted · collectible, in-person only"));
    if(mine)c.appendChild(el("div","mut loc","📍 "+(L||"Add your location so traders know where you are")));else c.appendChild(locLine(P(t.u)));
    c.appendChild(thumbRow(mine?ME().chain.slice(0,dIdx()+1).map(x=>x.photo):t.chain));
    if(!mine){c.appendChild(btn("pill","Offer a trade",()=>offerModal(t)));const rp=btn("pill g","Report",()=>reportModal(t.u,t.item));rp.style.marginLeft="8px";c.appendChild(rp)}
    return c}
  function list(){box.textContent="";const qq=q.toLowerCase();
    const showMine=ME().chain.length&&ME().listed&&ME().done==null&&(cat==="All"||cur().cat===cat)&&(!q||(cur().item+(cur().desc||"")).toLowerCase().includes(qq));
    if(showMine)box.appendChild(card(null,true));
    const r=S.traders.filter(t=>(cat==="All"||t.cat===cat)&&(!q||(t.item+t.want+t.u+(P(t.u).place||"")+(t.desc||"")).toLowerCase().includes(qq)));
    if(L){const km=t=>{const k=P(t.u).km;return k==null?Infinity:k};r.sort((a,b)=>km(a)-km(b));let g="";
      r.forEach(t=>{const k=km(t);const n=k<=5?"Near you":k<=15?"In your area":k<Infinity?"Farther away":"Distance unknown";if(n!==g){g=n;const hh=el("div","mut grp",n);box.appendChild(hh)}box.appendChild(card(t))})}
    else r.forEach(t=>box.appendChild(card(t)));
    if(!r.length){const e=el("div","card empty");
      if(!S.traders.length){e.appendChild(el("div","big","🌱"));e.appendChild(el("b","","You're early!"));
        e.appendChild(el("p","mut","No one else has listed an item yet. Start your chain, then invite friends so you have someone to trade with."));
        e.appendChild(row(btn("pill",ME().chain.length?"Invite friends":"Start my chain",()=>{if(!ME().chain.length){tab=1;render();return}share()})))}
      else e.appendChild(el("p","mut","Nothing matches. Try another word or category."));
      box.appendChild(e)}}
  list()}
async function share(){const url=location.origin;const t="Join me on clipup: trade a red paper clip up to something big. "+url;
  try{if(navigator.share){await navigator.share({title:"clipup",text:t,url:url});return}await navigator.clipboard.writeText(t);toast("Invite link copied. Paste it to your friends.")}catch(e){}}

/* ---------- profiles and trust ---------- */
const lvlOf=p=>p.t<3?"New":(p.t>=50&&p.r>=4.7?"Top trader":(p.t>=10&&p.r>=4.3?"Trusted":"Active"));
const ms=m=>m<1?"new":m<12?m+" mo":Math.floor(m/12)+" yr";
function monthsTxt(m){if(m<12)return m+(m===1?" month":" months");const y=Math.floor(m/12),r=m%12;return y+(y===1?" year":" years")+(r?" "+r+(r===1?" month":" months"):"")}
function trustBtn(u,back){const p=P(u);return btn("tag tl",(p.v?"✅ ":"")+"⭐ "+(p.r?p.r.toFixed(1):"–")+" · "+p.t+(p.t===1?" trade":" trades")+" · "+ms(p.m)+" · "+lvlOf(p),()=>profileModal(u,back))}
function profileModal(u,back){const p=P(u);const lv=lvlOf(p);
  modal(s=>{
    const h=el("div","hd");h.appendChild(av(p.n,true));const w=el("div");w.appendChild(el("b","",p.me?"Your profile · "+p.n:p.n));w.appendChild(el("div","mut",p.m<1?"Joined this month":"Member for "+monthsTxt(p.m)));h.appendChild(w);
    const tg=el("span","tag "+(lv==="New"?"pending":"accepted"),lv);tg.style.marginLeft="auto";h.appendChild(tg);s.appendChild(h);
    const g=el("div","stats");
    const stat=(a,b2)=>{const d=el("div");const x=el("b","",a);d.appendChild(x);d.appendChild(el("span","mut",b2));g.appendChild(d)};
    stat(p.t,"completed trades");stat(p.t+p.c?Math.round(p.t/(p.t+p.c)*100)+"%":"–","finished");stat(p.r?p.r.toFixed(1)+" ⭐":"–",p.rc+(p.rc===1?" review":" reviews"));s.appendChild(g);
    [p.c?p.c+" cancelled "+(p.c===1?"trade":"trades"):"No cancelled trades",p.v?"✅ Email confirmed":"Email not confirmed yet"].forEach(x=>{const d=el("div","mut",x);d.style.marginBottom="2px";s.appendChild(d)});
    const rh=el("b","","Reviews");rh.style.cssText="display:block;margin-top:14px";s.appendChild(rh);
    if(!p.rv.length)s.appendChild(el("p","mut",p.t<3?"New trader. Reviews will show up after the first trades.":"No reviews yet."));
    p.rv.slice(0,5).forEach(x=>{const d=el("div","rv");d.appendChild(el("b","",x[0]+"  "+"★".repeat(x[2])+"☆".repeat(5-x[2])));if(x[1])d.appendChild(el("div","mut",x[1]));s.appendChild(d)});
    const lg=el("p","mut","New: under 3 trades. Trusted: 10+ trades and 4.3+ rating. Top trader: 50+ trades and 4.7+.");lg.style.marginTop="12px";s.appendChild(lg);
    if(p.me)accountSection(s);
    s.appendChild(row(btn("pill g",back?"Back":"Close",back||closeM)))})}
function accountSection(s){const me=ME();
  const hdr=el("b","","Your account");hdr.style.cssText="display:block;margin-top:16px";s.appendChild(hdr);
  const box=el("div","acct");
  const e=el("div");e.appendChild(el("span","","✉️ "+me.email+" "));e.appendChild(el("span","tag "+(me.emailVerified?"accepted":"pending"),me.emailVerified?"confirmed":"not confirmed"));box.appendChild(e);
  const t=el("label");const cb=el("input");cb.type="checkbox";cb.checked=me.emailOffers;cb.onchange=()=>doA("settings",{emailOffers:cb.checked},cb.checked?"Offer emails on":"Offer emails off");
  t.append(cb,document.createTextNode(" Email me when I get an offer or one is accepted"));box.appendChild(t);
  if(!me.emailVerified)box.appendChild(el("div","mut","Offer emails are sent once your email is confirmed."));
  const r=el("div","row");r.style.marginTop="8px";
  if(!me.emailVerified)r.appendChild(btn("pill g","Resend confirmation",()=>doA("resendVerify",{},"Sent. Check your inbox.")));
  r.append(btn("pill g","Change email",emailModal),btn("pill g","Change password",passwordModal),btn("pill g","Log out",logout),btn("pill g danger","Delete account",deleteModal));
  box.appendChild(r);s.appendChild(box)}
function logout(){api("/api/logout",{}).then(j=>{closeM();authMode="signin";setState(j);toast("Logged out")}).catch(e=>toast(e.message))}
function emailModal(){modal(s=>{s.appendChild(el("h2","","Change email"));
  const e=field("email","New email","New email",120);e.value=ME().email;const p=field("password","Your password","Your password");p.autocomplete="current-password";s.append(e,p);
  s.appendChild(row(btn("pill","Save",()=>doA("email",{email:e.value.trim(),password:p.value},"Saved. We sent a confirmation link to your new email.",closeM)),btn("pill g","Cancel",()=>profileModal("you"))))})}
function passwordModal(){modal(s=>{s.appendChild(el("h2","","Change password"));
  const p=field("password","Current password","Current password");p.autocomplete="current-password";
  const n=field("password","New password ("+MIN_PW+"+ characters)","New password");n.autocomplete="new-password";s.append(p,n);
  s.appendChild(el("p","mut","Other devices where you're signed in will be signed out."));
  s.appendChild(row(btn("pill","Save",()=>{if(n.value.length<MIN_PW){toast("Use at least "+MIN_PW+" characters");return}doA("password",{password:p.value,newPassword:n.value},"Password changed",closeM)}),btn("pill g","Cancel",()=>profileModal("you"))))})}
function deleteModal(){modal(s=>{s.appendChild(el("h2","","Delete your account?"));
  s.appendChild(el("p","mut","This removes your profile, chain and listing for good. Open offers are closed. Past trades still show your name to the people you traded with. This can't be undone."));
  const p=field("password","Type your password to confirm","Password");p.autocomplete="current-password";s.appendChild(p);
  s.appendChild(row(btn("pill danger-solid","Delete my account",()=>doA("deleteAccount",{password:p.value},"Your account was deleted.",closeM)),btn("pill g","Cancel",()=>profileModal("you"))))})}
function rateModal(o,thenUpdate){let st=5;
  const after=()=>{closeM();if(thenUpdate)newItemModal()};
  modal(s=>{s.appendChild(el("h2","","How did the trade go?"));s.appendChild(el("p","mut","Rate your trade with "+o.who+". Reviews help others decide who to trade with."));
    const r1=el("div","row");const bs=[];const paint=()=>bs.forEach((b,i)=>{b.textContent=i<st?"★":"☆"});
    for(let i=1;i<=5;i++){const b=btn("star",i<=st?"★":"☆",()=>{st=i;paint()});b.setAttribute("aria-label",i+" stars");bs.push(b);r1.appendChild(b)}
    s.appendChild(r1);
    const ci=field("text","Add a short comment (optional)","Comment",160);s.appendChild(ci);
    s.appendChild(row(btn("pill","Submit review",()=>offA(o.id,"review",{stars:st,comment:ci.value.trim()},"Thanks for the review",after)),btn("pill g","Not now",after)))})}

/* ---------- offers ---------- */
function swapRow(aPhoto,aName,bPhoto,bName,aLabel,bLabel){const w=el("div","swap");
  const side=(p,n,l)=>{const d=el("div");if(p)d.appendChild(img(p,n,"sq"));d.appendChild(el("span","mut",l));d.appendChild(el("b","",n));return d};
  w.append(side(aPhoto,aName,aLabel),el("div","arrow","⇄"),side(bPhoto,bName,bLabel));return w}
function offerModal(t){
  if(!ME().chain.length){toast("Start your chain first");tab=1;render();return}
  if(ME().done!=null){toast("Your chain is finished. Add a new item on My chain to trade again.");tab=1;render();return}
  if(!ME().listed){toast("Trading is paused. Tap Resume trading on My chain to make offers.");tab=1;render();return}
  modal(s=>{
    s.appendChild(el("h2","","Offer a trade to "+t.u));s.appendChild(trustBtn(t.u,()=>offerModal(t)));s.appendChild(locLine(P(t.u)));
    s.appendChild(swapRow(cur().photo,cur().item,t.photo,t.item,"You give","You get"));
    const msg=field("text","Message","Message",200);msg.value="Fair swap?";s.appendChild(msg);
    s.appendChild(row(btn("pill","Send offer",()=>doA("offer",{to:t.u,msg:msg.value},"Offer sent to "+t.u,closeM)),btn("pill g","Cancel",closeM)))})}
function delOffer(o){modal(s=>{s.appendChild(el("h2","","Remove this offer?"));
  const act=o.status==="pending"?(o.dir==="out"?"This withdraws your offer and removes it from your list.":"This declines the offer and removes it from your list."):(o.status==="accepted"?"This cancels the trade and removes it from your list. A cancelled trade counts on your profile.":"It will be removed from your list.");
  s.appendChild(el("p","mut",act));
  s.appendChild(row(btn("pill","Remove",()=>offA(o.id,"remove",{},"Offer removed",closeM)),btn("pill g","Keep it",closeM)))})}
const STATUS={pending:"waiting",accepted:"accepted",declined:"declined",withdrawn:"withdrawn",cancelled:"cancelled",closed:"closed",done:"completed"};
function offers(m){
  m.appendChild(el("h2","","Offers"));
  const list=(S.offers||[]);
  if(!list.length){const e=el("div","card empty");e.appendChild(el("p","mut","No offers yet. Browse Discover and offer a trade."));e.appendChild(btn("pill","Go to Discover",()=>{tab=0;render()}));m.appendChild(e);return}
  const open=list.filter(o=>o.status==="pending"||o.status==="accepted"),past=list.filter(o=>!(o.status==="pending"||o.status==="accepted"));
  const section=(title,arr)=>{if(!arr.length)return;m.appendChild(el("div","mut grp",title));arr.forEach(o=>m.appendChild(offerCard(o)))};
  section("Open",open);section("Earlier",past)}
function offerCard(o){
    const c=el("div","card");const h=el("div","hd");h.appendChild(av(o.who));
    const w=el("div");w.appendChild(el("b","",o.who));w.appendChild(el("div","mut",o.dir==="in"?"Offered you a trade":"You sent an offer"));w.appendChild(trustBtn(o.who));h.appendChild(w);
    const tg=el("span","tag "+o.status,STATUS[o.status]||o.status);tg.style.marginLeft="auto";h.appendChild(tg);c.appendChild(h);
    c.appendChild(swapRow(o.myPhoto,o.myItem,o.theirPhoto,o.theirItem,"Yours","Theirs"));
    c.appendChild(locLine(P(o.who)));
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
    r.appendChild(btn("pill g","Remove",()=>delOffer(o)));r.appendChild(btn("pill g","Report",()=>reportModal(o.who,o.theirItem)));c.appendChild(r);return c}
function complete(o){
  modal(s=>{s.appendChild(el("h2","","Before you swap"));s.appendChild(el("p","mut","Tick each one to finish the trade. "+o.who+" confirms on their side too."));
    const p=P(o.who);if(p.place)s.appendChild(el("p","mut","They are in "+p.place+(p.km!=null?", about "+p.km.toFixed(1)+" km away":"")+". Pick a public place that suits you both."));
    if(o.meet)s.appendChild(el("p","dsc","📅 Meetup: "+o.meet.place+" · "+o.meet.when+(o.meet.status==="confirmed"?" (confirmed)":" (not confirmed yet)")));else s.appendChild(btn("pill g","Arrange meetup first",()=>room(o.id)));
    const ck=[];["We will meet in a public place","I will check the item first","We both agree it is a fair swap"].forEach(t=>{const l=el("label");const i=el("input");i.type="checkbox";i.onchange=()=>{fin.disabled=!ck.every(x=>x.checked)};ck.push(i);l.append(i,document.createTextNode(t));s.appendChild(l)});
    const fin=btn("pill ok","Trade done",()=>offA(o.id,"complete",{},null,()=>{const o2=findOffer(o.id);
      if(o2&&o2.status==="done"){closeM();toast("Chain moved up: "+o.theirItem);tab=1;render();rateModal(o2,true)}
      else{closeM();toast("Marked as done. Waiting for "+o.who+" to confirm.")}}));fin.disabled=true;
    s.appendChild(row(fin,btn("pill g","Not yet",closeM),btn("pill g","Cancel trade",()=>offA(o.id,"cancel",{},"Trade cancelled. Your item is still yours.",closeM))))})}
const PLACES=["Cafe","Shopping mall","Library","Busy park","Restaurant","Other public place"];
function room(id,bot,keep){
  const o=findOffer(id);if(!o)return;
  // keep what the user is typing when the chat refreshes
  const old=$("chatIn"),oldVal=old?old.value:"",hadFocus=old&&document.activeElement===old;
  if(keep&&curRoom!==id)return;
  modal(s=>{
    s.appendChild(el("h2","","Trade with "+o.who));const trb=trustBtn(o.who,()=>room(id));trb.style.marginBottom="8px";s.appendChild(trb);
    s.appendChild(locLine(P(o.who)));
    s.appendChild(swapRow(o.myPhoto,o.myItem,o.theirPhoto,o.theirItem,"Yours","Theirs"));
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
    const box=el("div","chat");
    if(!o.chat.length)box.appendChild(el("p","mut","Say hello and agree on the details."));
    o.chat.forEach(m=>box.appendChild(el("div","bubble "+(m.f==="me"?"me":"them"),m.x)));
    s.appendChild(box);
    const mr=el("div","row");const mi=el("input","f");mi.id="chatIn";mi.placeholder="Write a message";mi.maxLength=300;mi.setAttribute("aria-label","Message");mi.value=oldVal;
    const send=()=>{const v=mi.value.trim();if(!v)return;mi.value="";offA(id,"message",{text:v})};
    mi.onkeydown=e=>{if(e.key==="Enter")send()};mr.append(mi,btn("pill","Send",send));s.appendChild(mr);
    s.appendChild(el("p","mut","Keep chatting here. Only share a phone number if you're comfortable, and never send money or deposits."));
    s.appendChild(row(btn("pill g","Close",closeM)));
    box.scrollTop=box.scrollHeight;
    if(bot)s.scrollTop=s.scrollHeight;
    if(hadFocus)mi.focus()});
  curRoom=id}

/* ---------- My chain ---------- */
function delListing(){const cu=cur();const k=dIdx();modal(s=>{s.appendChild(el("h2","","Delete "+cu.item+"?"));s.appendChild(el("p","dsc","Use this only for a listing you made by mistake. If you like this item and want to keep it, use Pause trading, or Keep this item in your chain."));
  s.appendChild(el("p","mut",k>0?"This removes your posted item and takes your chain back one step. Open offers for it are closed.":"This removes your posted item and your whole chain. Open offers for it are closed. You can start a new chain any time."));
  s.appendChild(row(btn("pill","Delete listing",()=>doA("delete",{},"Listing deleted",closeM)),btn("pill g","Keep it",closeM)))})}
function newItemModal(){const cu=cur();if(!cu)return;const st={photo:""};
  modal(s=>{s.appendChild(el("h2","","Update your listing"));
    s.appendChild(el("p","mut","You now have "+cu.item+". Add your own photo and description so traders see the item exactly as you hold it."));
    if(cu.photo)s.appendChild(img(cu.photo,cu.item,"ph"));
    s.appendChild(pf(st,false));const cs=catSel(cu.cat);s.appendChild(cs);const ds=descBox();ds.value=cu.desc||"";s.appendChild(ds);
    const wi=field("text","What are you looking for next?","Looking for next",60);s.appendChild(wi);
    s.appendChild(row(btn("pill","Save listing",()=>gate(cu.item,ds.value.trim()+" "+wi.value.trim(),ok=>doA("edit",{cat:cs.value,desc:ds.value.trim(),photo:st.photo,want:wi.value.trim(),restrictedOk:ok},"Listing updated",closeM))),btn("pill g","Later",closeM)))})}
function editModal(){const cu=cur();const o={photo:cu.photo||""};
  modal(s=>{s.appendChild(el("h2","","Details for "+cu.item));s.appendChild(pf(o,true));const cs=catSel(cu.cat);s.appendChild(cs);const ds=descBox();ds.value=cu.desc||"";s.appendChild(ds);
    s.appendChild(row(btn("pill","Save",()=>gate(cu.item,ds.value.trim(),ok=>doA("edit",{cat:cs.value,desc:ds.value.trim(),photo:o.photo===cu.photo?"":o.photo,restrictedOk:ok},"Saved",closeM))),btn("pill g","Cancel",closeM)))})}
function withdraw(){
  if(!ME().listed){doA("resume",{},"Trading resumed");return}
  modal(s=>{s.appendChild(el("h2","","Pause trading for "+cur().item+"?"));s.appendChild(el("p","mut","It will be hidden from Discover and open offers will be closed. You can resume trading any time."));
    s.appendChild(row(btn("pill","Pause trading",()=>doA("pause",{},"Trading paused",closeM)),btn("pill g","Cancel",closeM)))})}
function keepModal(k){const x=ME().chain[k];
  modal(s=>{s.appendChild(el("h2","","Keep "+x.item+"?"));
    s.appendChild(el("p","mut","This finishes your chain with "+x.item+". Your listing is hidden and open offers are closed."));
    s.appendChild(row(btn("pill ok","Keep it",()=>doA("keep",{index:k},"Deal done. You kept "+x.item,closeM)),btn("pill g","Cancel",closeM)))})}
/** The form for a new item. kind "start" also asks for a goal and location. */
function itemForm(kind){
  const box=el("div");const ph={photo:""};
  box.appendChild(pf(ph,true));
  const it=field("text",kind==="start"?"What are you starting with? e.g. a red paper clip":"Name of the item, e.g. camp stove","Item name",60);box.appendChild(it);
  let g=null,lo=null;
  if(kind==="start"){g=field("text","Your goal, e.g. a bike","Goal",60);box.appendChild(g)}
  const cs=catSel();box.appendChild(cs);const ds=descBox();box.appendChild(ds);
  let who=null,lk=null;
  if(kind==="add"){const dt=document.createElement("details");dt.style.marginTop="10px";const sm=document.createElement("summary");sm.textContent="More details (optional): who you traded with, link to your video";dt.appendChild(sm);
    who=field("text","From whom?","From whom",40);lk=field("url","Link to your TikTok, Instagram or YouTube","Video link",300);dt.append(who,lk);box.appendChild(dt)}
  if(kind==="start"){lo=field("text","Where is the item? Area or city","Item location",60);lo.value=ME().loc.label;box.appendChild(lo);
    box.appendChild(el("p","mut","Every item needs a real photo. No adult items, firearms, drugs or illegal goods."))}
  const submit=btn("pill",kind==="start"?"Start trading":"Add item",()=>{
    if(!ph.photo){toast("Add a photo of your item first");return}
    if(!it.value.trim()){toast("Give your item a name");return}
    gate(it.value.trim()+(g?" "+g.value.trim():""),ds.value.trim(),ok=>{
      const body={item:it.value.trim(),cat:cs.value,desc:ds.value.trim(),photo:ph.photo,restrictedOk:ok};
      if(kind==="start"){body.goal=g.value.trim();body.loc=lo.value.trim();doA("start",body,"Your chain has started!")}
      else{body.who=who.value.trim();body.link=lk.value.trim();doA("add",body,"Item added")}})});
  submit.style.marginTop="12px";box.appendChild(submit);return box}
function myChain(m){
  const me=ME();
  if(!me.chain.length){
    const c=el("div","card");c.appendChild(el("h2","","Start your chain"));c.appendChild(el("p","mut","Pick something small you own. You'll trade it for something a little better, again and again."));
    c.appendChild(itemForm("start"));m.appendChild(c);return}

  // Add a new item (top)
  const acc=el("div","card");acc.appendChild(el("h2","","Add a new item to trade"));acc.appendChild(el("p","mut",me.done!=null?"Your chain is finished. Add a new item to start a new chain.":"Got something new, or swapped outside clipup? Add it here and it becomes your listing. Trades you finish inside clipup are added for you."));
  const ac=itemForm("add");ac.hidden=true;acc.appendChild(btn("pill","➕ Add a new item",()=>{ac.hidden=!ac.hidden}));acc.appendChild(ac);m.appendChild(acc);

  // Current item
  const c=el("div","card");const h=el("div","hd");h.appendChild(av(me.name));const w=el("div");w.appendChild(el("b","","you"));w.appendChild(el("div","mut","Trade "+(me.chain.length-1)+(me.goal?" · Goal: "+me.goal:"")));h.appendChild(w);c.appendChild(h);const mtb=trustBtn("you");mtb.style.margin="6px 0 0";c.appendChild(mtb);
  const cu=cur();
  if(cu.photo)c.appendChild(img(cu.photo,cu.item,"ph"));
  const hv=el("div","have");const d=el("div");d.appendChild(el("span","mut","You have now"));d.appendChild(el("b","",cu.item));hv.appendChild(d);c.appendChild(hv);
  if(cu.desc)c.appendChild(el("p","dsc",cu.desc));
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
  me.chain.forEach((x,k)=>{const s=el("div","step");if(x.photo)s.appendChild(img(x.photo,x.item,"thumb"));else s.appendChild(el("div","thumb ph0","•"));const dd=el("div");dd.appendChild(el("b","",x.item));if(x.desc)dd.appendChild(el("div","dsc",x.desc));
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
  const strip=el("div","strip");chainUpTo.forEach((x,i)=>{if(i)strip.appendChild(el("span","","→"));strip.appendChild(x.photo?img(x.photo,x.item,"sq"):el("span","",x.item))});sh.appendChild(strip);
  sh.appendChild(el("div","p2",chainUpTo.map(x=>x.item).join(" → ")));
  sh.appendChild(el("div","",(chainUpTo.length-1)+" trades"+(me.goal?" · heading for "+me.goal:"")));
  m.appendChild(sh);
  const cp=btn("pill g","Copy caption",async()=>{const t="My red paper clip chain: "+chainUpTo.map(x=>x.item).join(" → ")+(me.goal?" | Goal: "+me.goal:"")+" #redpaperclip "+location.origin;
    try{await navigator.clipboard.writeText(t);toast("Caption copied")}catch(e){toast("Copy not available here. Screenshot the card instead.")}});cp.style.marginTop="10px";m.appendChild(cp)}

/* ---------- Admin ---------- */
function adminPage(m){
  const A=S.admin;if(!A){m.appendChild(el("p","mut","Only admins can see this page."));return}
  m.appendChild(el("h2","","Admin"));
  const g=el("div","stats");[[A.members,"members"],[A.listings,"live listings"],[A.doneTrades,"completed trades"]].forEach(([a,b])=>{const d=el("div");d.appendChild(el("b","",a));d.appendChild(el("span","mut",b));g.appendChild(d)});m.appendChild(g);
  // reports
  const open=A.reports.filter(r=>r.status==="open");
  m.appendChild(el("div","mut grp","Reports to review ("+open.length+")"));
  if(!open.length)m.appendChild(el("div","card mut","Nothing to review. 🎉"));
  open.forEach(r=>{const c=el("div","card");const h=el("div","hd");if(r.photo)h.appendChild(img(r.photo,"","sq"));else h.appendChild(av(r.u));
    const w=el("div");w.appendChild(el("b","",r.u+" · "+r.item));w.appendChild(el("div","mut",r.reason+" · reported by "+r.by+" · "+ago(r.at)+(r.count>1?" · "+r.count+" reports in total":"")));h.appendChild(w);c.appendChild(h);
    if(r.note)c.appendChild(el("p","dsc","“"+r.note+"”"));
    if(!r.exists)c.appendChild(el("p","mut","This member has deleted their account."));
    const rr=el("div","row");rr.style.marginTop="8px";
    rr.appendChild(btn("pill g","Dismiss",()=>admA("dismiss",{report:r.id},"Report dismissed")));
    if(r.exists&&!r.banned){rr.appendChild(btn("pill g","Hide listing",()=>confirmModal("Hide "+r.u+"'s listing?","Their item leaves Discover and their open offers close. They can list again later.","Hide listing",()=>admA("hideListing",{u:r.u},"Listing hidden",closeM))));
      rr.appendChild(btn("pill danger-solid","Suspend member",()=>confirmModal("Suspend "+r.u+"?","They are signed out, can't sign in, and their listing disappears. You can undo this in the members list.","Suspend",()=>admA("ban",{u:r.u},r.u+" suspended",closeM))))}
    c.appendChild(rr);m.appendChild(c)});
  const done=A.reports.filter(r=>r.status!=="open");
  if(done.length){const dt=document.createElement("details");const sm=document.createElement("summary");sm.textContent="Handled reports ("+done.length+")";dt.appendChild(sm);
    done.forEach(r=>dt.appendChild(el("div","mut rv",r.u+" · "+r.reason+" → "+r.status+" by "+r.handledBy+" · "+ago(r.at))));m.appendChild(dt)}
  // members
  m.appendChild(el("div","mut grp","Members"));
  const f=el("input","f");f.type="search";f.placeholder="Find a member by name or email";f.style.width="100%";f.setAttribute("aria-label","Find a member");m.appendChild(f);
  const box=el("div");m.appendChild(box);
  const list=()=>{box.textContent="";const qq=f.value.toLowerCase();
    A.users.filter(u=>!qq||u.name.includes(qq)||u.email.includes(qq)).slice(0,50).forEach(u=>{
      const c=el("div","card urow");const h=el("div","hd");h.appendChild(av(u.name));const w=el("div");
      w.appendChild(el("b","",u.name+(u.admin?" · admin":"")+(u.banned?" · suspended":"")));
      w.appendChild(el("div","mut",u.email+(u.verified?" ✅":"")+" · joined "+ago(u.joined)+" · "+u.trades+" trades"+(u.reports?" · "+u.reports+" reports":"")));h.appendChild(w);c.appendChild(h);
      if(u.name!==ME().name){const rr=el("div","row");rr.style.marginTop="8px";
        rr.appendChild(btn("pill g","Reset password",()=>confirmModal("Reset "+u.name+"'s password?","You'll get a temporary password to give them. They should change it after signing in.","Reset",()=>admA("resetPassword",{u:u.name},null,j=>{modal(s=>{s.appendChild(el("h2","","Temporary password"));s.appendChild(el("p","mut","Give this to "+u.name+" privately. They should change it after signing in."));s.appendChild(el("p","code",j.extra.tempPassword));s.appendChild(row(btn("pill","Done",closeM)))})}))));
        if(u.banned)rr.appendChild(btn("pill g","Unsuspend",()=>admA("unban",{u:u.name},u.name+" can sign in again")));
        else if(!u.admin){rr.appendChild(btn("pill g","Make admin",()=>confirmModal("Make "+u.name+" an admin?","Admins can review reports, suspend members and reset passwords.","Make admin",()=>admA("makeAdmin",{u:u.name},u.name+" is now an admin",closeM))));
          rr.appendChild(btn("pill g danger","Suspend",()=>confirmModal("Suspend "+u.name+"?","They are signed out, can't sign in, and their listing disappears.","Suspend",()=>admA("ban",{u:u.name},u.name+" suspended",closeM))))}
        c.appendChild(rr)}
      box.appendChild(c)})};
  f.oninput=list;list();
  // emails not sent
  if(!A.mailLive){m.appendChild(el("div","mut grp","Emails (not sent: no email service connected yet)"));
    const n=el("div","card");n.appendChild(el("p","mut","Until you connect Brevo (see the README), emails aren't delivered. They're listed here so you can still pass on a confirmation or reset link by hand."));
    (A.outbox||[]).slice(0,10).forEach(x=>{const d=document.createElement("details");const sm=document.createElement("summary");sm.textContent=x.to+" · "+x.subject+" · "+ago(x.at);d.appendChild(sm);d.appendChild(el("pre","mail",x.text));n.appendChild(d)});
    if(!(A.outbox||[]).length)n.appendChild(el("p","mut","None yet."));
    m.appendChild(n)}}
function confirmModal(title,text,yes,fn){modal(s=>{s.appendChild(el("h2","",title));s.appendChild(el("p","mut",text));s.appendChild(row(btn("pill",yes,fn),btn("pill g","Cancel",closeM)))})}

/* ---------- page ---------- */
function updateBadge(){
  if(!S.signedIn)return;
  const n=S.offers.filter(o=>(o.status==="pending"&&o.dir==="in")||(o.status==="accepted"&&!o.myDone)).length;
  const nb=$("n2");nb.textContent="Offers";if(n)nb.appendChild(el("span","bd",n));
  const ab=$("n3");ab.hidden=!(S.me&&S.me.admin);
  if(S.admin){const k=S.admin.reports.filter(r=>r.status==="open").length;ab.textContent="Admin";if(k)ab.appendChild(el("span","bd",k))}}
function render(){
  const m=$("m");m.textContent="";
  $("nav").hidden=!S.signedIn;$("meBtn").hidden=!S.signedIn;
  if(S.loading){m.appendChild(el("p","mut","Loading…"));return}
  if(!S.signedIn){if(!$("sh").querySelector("[aria-label='New password']"))closeM();auth(m);return}
  if(tab===3&&!S.me.admin)tab=0;
  $("meBtn").textContent="";$("meBtn").appendChild(av(S.me.name));
  [0,1,2,3].forEach(i=>$("n"+i).classList.toggle("on",tab===i));
  updateBadge();
  [discover,myChain,offers,adminPage][tab](m)}
[0,1,2,3].forEach(i=>$("n"+i).onclick=()=>{tab=i;render();scrollTo(0,0);api("/api/state").then(j=>{if(tab===i)setState(j)}).catch(()=>{})});
$("meBtn").onclick=()=>profileModal("you");
document.addEventListener("visibilitychange",()=>{if(!document.hidden)poll()});
window.addEventListener("hashchange",()=>{handleHash();render()});
handleHash();
api("/api/state").then(j=>setState(j)).catch(e=>{S={signedIn:false};render();toast(e.message)});
render();
