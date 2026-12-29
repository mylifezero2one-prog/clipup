/* clipup page: everything is saved on the Play server through /api */
"use strict";
const $=id=>document.getElementById(id);
const el=(t,c,x)=>{const e=document.createElement(t);if(c)e.className=c;if(x!==undefined)e.textContent=x;return e};
const CATS=["All","Tech","Home","Fun","Outdoors","Fashion","Books","Music","Sports","Toys & games","Art & crafts","Vehicles","Tools","Food & drink","Experiences & services","Other"];
const MIN_PW=8;
const PRICES={pro_month:"$1.99",pro_year:"$19.99",max_month:"$4.99",max_year:"$49.99",idcheck:"$1.99"};

let S={signedIn:false,loading:true},lastJson="",page="discover",cat="All",q="",curRoom=null,authMode="landing",onbStep=0,planYearly=true;
const ME=()=>S.me;
const P=u=>{const n=(u==="you"?S.me.name:u);return (S.profiles&&S.profiles[n])||{n:n,m:0,days:0,t:0,c:0,r:0,rc:0,v:false,rv:[],items:[],place:"",me:false}};
const findOffer=id=>(S.offers||[]).find(o=>o.id===id);
const chainById=id=>(ME().chains||[]).find(c=>c.id===id);
const curItem=c=>c.items[c.curIdx];
const liveChains=()=>ME().chains.filter(c=>c.active&&c.listed&&!c.hidden);
const planName=p=>({free:"Free",pro:"Pro",max:"Max"})[p]||p;

/* ---------- talking to the server ---------- */
async function api(path,body){
  const opt={method:body===undefined?"GET":"POST",headers:{"X-Requested-With":"clipup"},credentials:"same-origin"};
  if(body!==undefined){opt.headers["Content-Type"]="application/json";opt.body=JSON.stringify(body)}
  let r;try{r=await fetch(path,opt)}catch(e){throw new Error("Can't reach the server. Check your connection.")}
  let j={};try{j=await r.json()}catch(e){}
  if(r.status===401){setState({signedIn:false,google:S.google||""});throw new Error(j.error||"Please sign in.")}
  if(!r.ok)throw new Error(j.error||("Something went wrong (error "+r.status+"). Try again."));
  return j}
/** POST an action; on success update the page, show msg, then run after(). */
let busy=false;
function go(path,body,msg,after){
  if(busy)return Promise.resolve(null);busy=true;document.body.classList.add("busy");
  const done=()=>{busy=false;document.body.classList.remove("busy")};
  return api(path,body||{}).then(j=>{done();setState(j);if(msg)toast(msg);if(after)after(j);return j},e=>{done();toast(e.message);return null})}
const doA=(a,b,msg,after)=>go("/api/do/"+a,b,msg,after);
const offA=(id,a,b,msg,after)=>go("/api/offers/"+encodeURIComponent(id)+"/"+a,b,msg,after);

function setState(j,fromPoll){
  const js=JSON.stringify(j);if(js===lastJson)return;
  if(S.signedIn&&j.signedIn&&S.me&&j.me&&S.me.name===j.me.name)notifyChanges(S,j);
  S=j;lastJson=js;if(typeof claimInvite==="function")setTimeout(claimInvite,0);
  if(fromPoll){
    updateBadge();
    if(curRoom&&findOffer(curRoom))room(curRoom,true,true);
    const a=document.activeElement;const typing=a&&$("m").contains(a)&&/INPUT|TEXTAREA|SELECT/.test(a.tagName);
    if(!typing)render();
    return}
  render();
  if(curRoom&&findOffer(curRoom)&&$("md").classList.contains("open"))room(curRoom,true,true)}
function notifyChanges(a,b){
  const old={};(a.offers||[]).forEach(o=>old[o.id]=o);
  for(const o of b.offers||[]){const p=old[o.id];
    if(!p){if(o.dir==="in"&&o.status==="pending"){toast("New offer from "+o.who);return}continue}
    if(p.status==="pending"&&o.status==="accepted"&&o.dir==="out"){toast(o.who+" accepted your offer");return}
    if(p.status!=="done"&&o.status==="done"){toast("Trade with "+o.who+" is done. Your chain moved up.");return}
    if(o.meet&&o.meet.mine&&o.meet.status==="confirmed"&&(!p.meet||p.meet.status!=="confirmed")){toast(o.who+" confirmed the meetup");return}
    if(o.meet&&!o.meet.mine&&(!p.meet||p.meet.when!==o.meet.when||p.meet.place!==o.meet.place)){toast(o.who+" proposed a meetup");return}
    if(o.chat.length>p.chat.length&&o.chat[o.chat.length-1].f==="them"&&curRoom!==o.id){toast("New message from "+o.who);return}}
  const pa=a.profiles&&a.profiles[a.me.name],pb=b.profiles&&b.profiles[b.me.name];
  if(pa&&pb&&pb.rc>pa.rc&&pb.rv[0]){toast(pb.rv[0][0]+" left you a "+pb.rv[0][2]+"-star review");return}
  if(a.me.plan.name!==b.me.plan.name&&b.me.plan.name!=="free"){toast("You're on "+planName(b.me.plan.name)+" now. Enjoy!");return}
  if(b.me.id.credits>a.me.id.credits){toast("Payment received. You can start your ID check in Settings.");return}
  if(!a.me.id.verified&&b.me.id.verified){toast("You're verified.");return}
  const hid=b.me.chains.find(c=>c.hidden&&!(a.me.chains.find(x=>x.id===c.id)||{}).hidden);
  if(hid)toast("One of your listings was hidden. See My chain.")}
async function poll(){if(!S.signedIn||document.hidden)return;try{setState(await api("/api/state"),true)}catch(e){}}
setInterval(poll,4000);

/* ---------- small helpers ---------- */
function toast(m){const t=$("toast");t.textContent=m;t.classList.add("on");clearTimeout(toast.h);toast.h=setTimeout(()=>t.classList.remove("on"),3400)}
const safeUrl=u=>/^https?:\/\//i.test(u||"");
function modal(build){curRoom=null;const s=$("sh");s.textContent="";build(s);$("md").classList.add("open");s.scrollTop=0}
const closeM=()=>{curRoom=null;$("md").classList.remove("open")};
$("md").onclick=e=>{if(e.target.id==="md")closeM()};
document.addEventListener("keydown",e=>{if(e.key==="Escape"){closeM();closeMenu()}});
function btn(c,t,f){const b=el("button",c,t);b.type="button";b.onclick=f;return b}
function row(...kids){const r=el("div","row");r.style.marginTop="12px";r.append(...kids.filter(Boolean));return r}
function field(type,ph,label,max){const i=el("input");i.type=type;i.placeholder=ph;i.setAttribute("aria-label",label||ph);if(max)i.maxLength=max;i.style.cssText="width:100%;margin-top:8px";return i}
function loadScript(src){return new Promise((ok,bad)=>{const ex=document.querySelector('script[src="'+src+'"]');if(ex){if(ex.dataset.ready)ok();else{ex.addEventListener("load",()=>ok());ex.addEventListener("error",bad)}return}
  const s=document.createElement("script");s.src=src;s.async=true;s.onload=()=>{s.dataset.ready="1";ok()};s.onerror=bad;document.head.appendChild(s)})}
/** A round avatar: the member's photo, or their initial on a colour made from their name. */
function av(name,photo,big){const a=el("div","av"+(big?" big":""));
  if(photo){const i=el("img");i.src=photo;i.alt="";a.appendChild(i);return a}
  a.textContent=(name||"?").replace(/[^a-z0-9]/gi,"").charAt(0).toUpperCase()||"?";
  let h=0;for(const ch of name||"")h=(h*31+ch.charCodeAt(0))%360;a.style.background="hsl("+h+" 35% 42%)";a.style.color="#fff";return a}
function img(src,alt,cls){const i=el("img",cls);i.src=src;i.alt=alt||"";i.loading="lazy";return i}
const MAXPH=5;
function photosOf(x){return x&&x.photos&&x.photos.length?x.photos:(x&&x.photo?[x.photo]:[])}
/** An item's photos: one picture, or a row you swipe through with a 1 / 3 counter. */
function gallery(list,alt){if(!list.length)return null;if(list.length===1)return img(list[0],alt,"ph");
  const w=el("div","gal");const sc=el("div","galrow");list.forEach((u,k)=>sc.appendChild(img(u,alt+" photo "+(k+1),"ph")));
  const n=el("span","galn","1 / "+list.length);sc.onscroll=()=>{const k=Math.round(sc.scrollLeft/Math.max(1,sc.clientWidth));n.textContent=(k+1)+" / "+list.length};
  w.append(sc,n);return w}
function thumbRow(urls){const p=el("div","path");urls.forEach(u=>{const s=el("span");if(u)s.appendChild(img(u,"","mini"));else s.textContent="•";p.appendChild(s)});return p}
function timeOn(p){const d=p.days||0;if(d<1)return "new on clipup";if(d<30)return d+(d===1?" day":" days")+" on clipup";const m=Math.floor(d/30);if(m<12)return m+(m===1?" month":" months")+" on clipup";const y=Math.floor(m/12);return y+(y===1?" year":" years")+" on clipup"}
function logoIcon(){const i=document.createElement("img");i.src="/icon-192.png";i.alt="";i.className="bigicon";return i}
/** The trader info line: rating · trades · time on clipup · ✅ Verified. Plain text, not clickable. */
function infoLine(u){const p=P(u);const parts=[p.rc?"★ "+p.r.toFixed(1):"No ratings yet",p.t+(p.t===1?" trade":" trades"),timeOn(p)];
  const d=el("div","info",parts.join(" · "));if(p.v)d.appendChild(el("span","vbadge"," · Verified"));return d}
/** Name row: picture + username (both open the profile), plan badge, optional tag. */
function who(u,tag){const p=P(u);const h=el("div","hd");const a=av(p.n,p.photo);a.classList.add("tap");a.onclick=()=>profileModal(u);h.appendChild(a);
  const w=el("div","who");const nm=btn("name",p.n,()=>profileModal(u));w.appendChild(nm);
  if(p.plan)w.appendChild(el("span","tag plan "+p.plan,planName(p.plan)));if(tag)w.appendChild(el("span","tag yours",tag));
  w.appendChild(infoLine(u));h.appendChild(w);return h}
function readPhoto(f,cb){
  if(!/^image\//.test(f.type)){toast("Pick a photo (JPG or PNG)");return}
  const r=new FileReader();r.onload=()=>{const im=new Image();im.onload=()=>{const k=Math.min(1,1024/Math.max(im.width,im.height));const c=document.createElement("canvas");c.width=Math.round(im.width*k);c.height=Math.round(im.height*k);c.getContext("2d").drawImage(im,0,0,c.width,c.height);
    let qy=.82,d=c.toDataURL("image/jpeg",qy);while(d.length>900000&&qy>.4){qy-=.1;d=c.toDataURL("image/jpeg",qy)}
    photoCheck(c).then(okPhoto=>{if(okPhoto)cb(d)})};im.onerror=()=>toast("Could not read that image");im.src=r.result};r.readAsDataURL(f)}
/** Quick check in the browser (nsfwjs) before a photo is uploaded. The AI agent checks again on the server. */
async function photoCheck(canvas){
  toast("Checking photo…");
  try{await loadScript("/assets/lib/nsfw-check.js");
    const preds=await window.clipupPhotoCheck(canvas);const p={};preds.forEach(x=>p[x.className]=x.probability);
    if((p.Porn||0)>0.6||(p.Hentai||0)>0.6||(p.Sexy||0)>0.9){toast("This photo can't be used on clipup. Please pick another one.");return false}
  }catch(e){/* the check couldn't load; the server-side check still runs */}
  $("toast").classList.remove("on");return true}
/** Photo picker for up to 5 photos. o.photos holds data URLs (new) or /photos/ addresses (kept). The first is the main photo. */
function pfm(o){const w=el("div","pgrid");
  const draw=()=>{w.textContent="";
    o.photos.forEach((u,k)=>{const t=el("div","pthumb");const im=img(u,"Photo "+(k+1));t.appendChild(im);
      if(k===0)t.appendChild(el("span","pmain","Main"));
      else{t.title="Make this the main photo";im.onclick=()=>{o.photos.unshift(o.photos.splice(k,1)[0]);draw()}}
      const x=btn("pdel","✕",()=>{o.photos.splice(k,1);draw()});x.setAttribute("aria-label","Remove photo "+(k+1));t.appendChild(x);w.appendChild(t)});
    if(o.photos.length<MAXPH){const a=el("label","padd");a.appendChild(el("span","","+"));a.appendChild(el("small","",o.photos.length?"Add photo "+(o.photos.length+1)+"/"+MAXPH:"Add photos"));
      const i=el("input");i.type="file";i.accept="image/*";i.multiple=true;i.hidden=true;
      i.onchange=()=>{const fs=[...i.files].slice(0,MAXPH-o.photos.length);if(i.files.length>fs.length)toast("Up to "+MAXPH+" photos per item.");
        const next=()=>{const f=fs.shift();if(!f){draw();return}readPhoto(f,d=>{if(o.photos.length<MAXPH)o.photos.push(d);draw();next()})};next()};
      a.appendChild(i);w.appendChild(a)}};
  draw();const box=el("div");box.appendChild(w);box.appendChild(el("p","mut small","Up to "+MAXPH+" photos. The first one is the main photo; tap another to make it the main one."));return box}
function catSel(v){const s=el("select");CATS.slice(1).forEach(x=>s.appendChild(new Option(x,x)));s.value=v||"Other";s.setAttribute("aria-label","Category");s.style.cssText="width:100%;margin-top:8px";return s}
function descBox(){const t=el("textarea");t.placeholder="Describe it: condition, size, anything a trader should know";t.maxLength=300;t.setAttribute("aria-label","Description");return t}
function locLine(p){const near=p.km!=null&&p.km<=5;return el("div","mut loc"+(near?" near":""),(p.place||"Location not shared")+(p.km!=null?" · "+(p.km<1?"under 1 km":p.km.toFixed(1)+" km")+" away · "+p.dir:""))}
/** "By … you agree to the Terms and …" with real links. */
function agree(lead,links){const p=el("p","mut small agree",lead);links.forEach(([t,h],i)=>{if(i)p.appendChild(document.createTextNode(i===links.length-1?" and ":", "));const a=el("a","",t);a.href=h;a.target="_blank";a.rel="noopener";p.appendChild(a)});p.appendChild(document.createTextNode("."));return p}
function goPage(p){page=p;closeMenu();render();scrollTo(0,0)}

/* ---------- links from emails and other sites: #reset=, #verify=, #offers, #idcheck, #plans, #settings ---------- */
function handleHash(){
  const h=location.hash.slice(1);if(!h)return;
  const [k,v]=h.split("=");history.replaceState(null,"",location.pathname);
  if(k==="reset"&&v)resetModal(v);
  else if(k==="verify"&&v)api("/api/verify-email",{token:v}).then(j=>{toast(j.message);return api("/api/state").then(x=>setState(x))}).catch(e=>toast(e.message));
  else if(k==="signup"||k==="join")authMode="signup";
  else if(k==="offers")page="offers";
  else if(k==="plans")page="plans";
  else if(k==="settings")page="settings";
  else if(k==="idcheck"){page="settings";api("/api/id/refresh",{}).then(j=>{setState(j);const st=j.me.id;
    toast(st.verified?"You're verified.":st.status==="Declined"?"The ID check didn't pass."+(st.credits?" You have a free retry in Settings.":""):"Your ID check is being reviewed. We'll update your profile when it's done.")}).catch(()=>{})}}
function resetModal(token){
  modal(s=>{s.appendChild(el("h2","","Choose a new password"));
    const p1=field("password","New password ("+MIN_PW+"+ characters)","New password");p1.autocomplete="new-password";
    const p2=field("password","Type it again","Repeat password");p2.autocomplete="new-password";s.append(p1,p2);
    s.appendChild(row(btn("pill","Save password",()=>{if(p1.value.length<MIN_PW){toast("Use at least "+MIN_PW+" characters");return}if(p1.value!==p2.value){toast("The two passwords don't match");return}
      api("/api/reset",{token:token,password:p1.value}).then(j=>{closeM();authMode="signin";setState({signedIn:false,google:S.google||""});toast(j.message)}).catch(e=>toast(e.message))}),btn("pill g","Cancel",closeM)))})}

/* ---------- sign in ---------- */
function googleButton(box){
  const id=S.google||(S.services&&S.services.google);if(!id)return;
  const wrap=el("div","gbtn");box.appendChild(wrap);box.appendChild(el("div","or","or"));
  loadScript("https://accounts.google.com/gsi/client").then(()=>{
    google.accounts.id.initialize({client_id:id,callback:r=>api("/api/google",{credential:r.credential}).then(j=>{onbStep=0;page="discover";setState(j);toast("Welcome, "+j.me.name+"!")}).catch(e=>toast(e.message))});
    google.accounts.id.renderButton(wrap,{theme:"outline",size:"large",text:"continue_with",shape:"pill",width:300})}).catch(()=>{wrap.remove()})}
function auth(m){
  if(authMode==="landing")return; // the public homepage shows; the form opens from "Join free" / "Sign in"
  const c=el("div","card auth");c.appendChild(logoIcon());
  const title={signin:"Welcome back",signup:"Join clipup",forgot:"Forgot your password?"}[authMode];
  c.appendChild(el("h2","",title));
  c.appendChild(el("p","mut",authMode==="forgot"?"Enter your username or email. We'll send you a link to choose a new password."
    :"Trade a red paper clip up to something big, one swap at a time, with people near you."));
  if(authMode!=="forgot")googleButton(c);
  const n=field("text",authMode==="signup"?"Username":"Username or email","Username");n.autocomplete="username";n.maxLength=authMode==="signup"?20:120;
  const e=field("email","Email","Email");e.autocomplete="email";e.maxLength=120;
  const p=field("password",authMode==="signup"?"Password ("+MIN_PW+"+ characters)":"Password","Password");p.autocomplete=authMode==="signup"?"new-password":"current-password";
  c.appendChild(n);if(authMode==="signup")c.appendChild(e);if(authMode!=="forgot")c.appendChild(p);
  const submit=()=>{
    if(authMode==="forgot"){if(!n.value.trim()){toast("Enter your username or email");return}
      api("/api/forgot",{who:n.value.trim()}).then(j=>{authMode="signin";render();toast(j.message)}).catch(x=>toast(x.message));return}
    if(!n.value.trim()||!p.value){toast("Fill in all the fields");return}
    const body={name:n.value.trim(),password:p.value};if(authMode==="signup")body.email=e.value.trim();
    api(authMode==="signup"?"/api/signup":"/api/login",body).then(j=>{onbStep=0;page="discover";setState(j);
      toast(authMode==="signup"?"Welcome to clipup, "+j.me.name+"!":"Welcome back, "+j.me.name)}).catch(x=>toast(x.message))};
  [n,e,p].forEach(x=>x.onkeydown=ev=>{if(ev.key==="Enter")submit()});
  const main=btn("pill",{signin:"Sign in",signup:"Create account",forgot:"Send reset link"}[authMode],submit);main.style.width="100%";main.style.marginTop="14px";c.appendChild(main);
  const links=el("div","links");
  if(authMode==="signin"){links.append(btn("lnk","Create an account",()=>{authMode="signup";render()}),btn("lnk","Forgot password?",()=>{authMode="forgot";render()}))}
  else links.append(btn("lnk","Back to sign in",()=>{authMode="signin";render()}));
  c.appendChild(links);
  if(authMode==="signup")c.appendChild(el("p","mut","Usernames: 3 to 20 letters, numbers, dots or underscores. Your email is never shown to other members."));
  if(authMode!=="forgot")c.appendChild(agree("By continuing, you confirm you're 18 or older and agree to the ",[["Terms","/terms"],["Privacy Policy","/privacy"]]));
  m.appendChild(c)}

/* ---------- sign-up steps (onboarding) ---------- */
function onbSteps(){const me=ME(),st=[];if(me.google&&me.canRename)st.push("username");if(!me.emailVerified)st.push("email");st.push("location","start");return st}
function finishOnboarding(to){doA("onboarded",{},null,()=>{page=to||"discover";render()})}
function onboarding(m){
  const steps=onbSteps();if(onbStep>=steps.length){finishOnboarding();return}
  const step=steps[onbStep],me=ME();const next=()=>{onbStep++;render();scrollTo(0,0)};
  const c=el("div","card auth onb");
  const dots=el("div","dots");steps.forEach((s,i)=>dots.appendChild(el("span",i<=onbStep?"on":"")));c.appendChild(dots);
  if(step==="username"){c.appendChild(el("h2","","Choose your username"));c.appendChild(el("p","mut","This is how other traders see you."));
    const n=field("text","Username","Username",20);n.value=me.name;c.appendChild(n);
    c.appendChild(row(btn("pill","Continue",()=>{const v=n.value.trim().toLowerCase();if(v===me.name){next();return}doA("username",{name:v},null,()=>next())})))}
  else if(step==="email"){c.appendChild(el("h2","","Confirm your email"));
    c.appendChild(el("p","mut","We sent a link to "+me.email+". Open it to confirm your email. You can also do this later in Settings."));
    c.appendChild(row(btn("pill","I've confirmed it",()=>api("/api/state").then(j=>{setState(j);if(j.me.emailVerified){toast("Email confirmed");}else toast("Not confirmed yet. Check your inbox and spam folder.")})),
      btn("pill g","Resend link",()=>doA("resendVerify",{},"Sent again. Check your inbox.")),btn("lnk","Skip for now",next)))}
  else if(step==="location"){c.appendChild(el("h2","","Where are you?"));
    c.appendChild(el("p","mut","Traders near you show first. Others see only your area name and a rough distance, never your address."));
    locForm(c,()=>next());c.appendChild(row(btn("lnk","Skip for now",next)))}
  else if(step==="start"){c.appendChild(el("h2","","Start your first chain"));c.appendChild(el("p","mut","Pick something small you own. You'll trade it for something a little better, again and again."));
    c.appendChild(itemForm("start",()=>finishOnboarding("chain")));c.appendChild(row(btn("lnk","Look around first",()=>finishOnboarding("discover"))))}
  m.appendChild(c)}

/* ---------- location ---------- */
function locForm(box,done){const i=field("text","Area or city, e.g. Johar Town, Lahore","Your area or city",60);i.value=ME().loc.label;box.appendChild(i);
  let pos=null;// position from "Use my current location", kept until saved
  i.oninput=()=>{if(!i.value.trim())pos=null};
  const save=()=>{const v=i.value.trim();if(!v){toast(pos?"Type the name of your area, then tap Save":"Type your area first");i.focus();return}
    const body={label:v};if(pos){body.lat=pos[0];body.lng=pos[1]}doA("location",body,"Location saved",done)};
  const here=btn("pill g","Use my current location",()=>{if(!navigator.geolocation){toast("Location is not available here. Type your area instead.");return}
    here.disabled=true;here.textContent="Finding you…";
    const reset=()=>{here.disabled=false;here.textContent="Use my current location"};
    navigator.geolocation.getCurrentPosition(p=>{pos=[p.coords.latitude,p.coords.longitude];
      api("/api/place",{lat:pos[0],lng:pos[1]}).then(j=>j.label).catch(()=>"").then(name=>{reset();
        if(name){i.value=name;save()}
        else{i.value="";i.focus();toast("Got your position, but not the area name. Type your area, then tap Save.")}})},
      ()=>{reset();toast("Could not get your location. Type your area instead.")},{timeout:10000,maximumAge:600000})});
  box.appendChild(row(btn("pill","Save",save),here))}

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
  add("How it's checked","Photos are checked as you add them, and an automatic reviewer looks at every listing and report. If your listing is hidden by mistake, you can appeal once from My chain.");
  add("Local laws","Laws differ by country and region. You are responsible for following the rules where you live.");
  s.appendChild(row(btn("pill","Got it",closeM)))})}
function reportModal(u,chain,item){
  modal(s=>{s.appendChild(el("h2","","Report this listing"));s.appendChild(el("p","mut",u+" · "+item));
    const sel=el("select");["Sexual or adult item","Weapon or dangerous item","Illegal or stolen goods","Scam or fake item","Photo doesn't match","Rude or unsafe behaviour","Something else"].forEach(x=>sel.appendChild(new Option(x,x)));sel.setAttribute("aria-label","Reason");sel.style.width="100%";s.appendChild(sel);
    const nt=descBox();nt.placeholder="Anything else we should know? (optional)";s.appendChild(nt);
    s.appendChild(row(btn("pill","Send report",()=>doA("report",{u:u,chain:chain||"",item:item,reason:sel.value,note:nt.value.trim()},"Thanks. The report will be reviewed, and this listing is now hidden for you.",closeM)),btn("pill g","Cancel",closeM)))})}

/* ---------- ads (Free and Pro only) ---------- */
function adBlock(){const ads=S.services&&S.services.ads;if(!ads)return null;
  const box=el("div","card ad");box.appendChild(el("span","tag adtag","Ad"));
  const ins=el("ins","adsbygoogle");ins.style.display="block";ins.dataset.adClient=ads.client;if(ads.slot)ins.dataset.adSlot=ads.slot;ins.dataset.adFormat="auto";ins.dataset.fullWidthResponsive="true";box.appendChild(ins);
  loadScript("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client="+encodeURIComponent(ads.client)).then(()=>{try{(window.adsbygoogle=window.adsbygoogle||[]).push({})}catch(e){}}).catch(()=>box.remove());
  return box}

/* ---------- Discover ---------- */
const seenSent=new Set();
function markSeen(ids){const fresh=ids.filter(i=>!seenSent.has(i));if(!fresh.length)return;fresh.forEach(i=>seenSent.add(i));api("/api/do/seen",{ids:fresh}).catch(()=>{})}
function discover(m){
  const L=ME().loc.label;
  m.appendChild(el("h2","",L?"Trades near you":"Items up for trade"));
  const top=el("div","row");top.style.marginBottom="12px";top.appendChild(btn("pill g small","Trading rules",rulesModal));
  if(!L)top.appendChild(btn("lnk setloc","Set your location to see items near you",()=>goPage("settings")));
  m.appendChild(top);
  const f=el("input","f");f.type="search";f.placeholder="Search items";f.value=q;f.setAttribute("aria-label","Search items");f.style.width="100%";f.style.marginBottom="10px";
  f.oninput=()=>{q=f.value;list()};m.appendChild(f);
  const ch=el("div","chips");CATS.forEach(c=>ch.appendChild(btn(c===cat?"on":"",c,()=>{cat=c;render()})));m.appendChild(ch);
  const box=el("div");m.appendChild(box);
  function card(t,mine){
    const c=el("div","card");c.appendChild(who(mine?ME().name:t.u,mine?"Yours":null));
    if(t.boosted)c.appendChild(el("span","tag boost","Boosted"));
    {const g=gallery(photosOf(t),t.item);if(g)c.appendChild(g)}
    const hv=el("div","have");const d=el("div");d.appendChild(el("span","mut","Has · "+t.cat));d.appendChild(el("b","",t.item));d.appendChild(el("span","mut","Looking for: "+t.want));hv.appendChild(d);c.appendChild(hv);
    if(t.desc)c.appendChild(el("p","dsc",t.desc));
    if(t.restricted)c.appendChild(el("span","tag warn","Restricted: collectible, in person only"));
    c.appendChild(mine?el("div","mut loc",L||"No location set"):locLine(P(t.u)));
    c.appendChild(thumbRow(t.history));
    if(!mine){c.appendChild(row(btn("pill","Offer a trade",()=>offerModal(t)),btn("pill g","Share",()=>shareItem(t.u,t.chain,t.item)),btn("pill g","Report",()=>reportModal(t.u,t.chain,t.item))))}
    else c.appendChild(row(btn("pill g","Share",()=>shareItem(ME().name,t.chain,t.item))));
    return c}
  function list(){box.textContent="";const qq=q.toLowerCase();const match=t=>(cat==="All"||t.cat===cat)&&(!q||(t.item+t.want+t.u+(P(t.u).place||"")+(t.desc||"")).toLowerCase().includes(qq));
    const mine=liveChains().map(c=>{const it=curItem(c);return Object.assign({},it,{u:ME().name,chain:c.id,want:c.want||"Open to offers",history:c.items.slice(0,c.curIdx+1).map(x=>x.photo),boosted:c.boosted})}).filter(match);
    mine.forEach(t=>box.appendChild(card(t,true)));
    let r=S.traders.filter(match);
    const km=t=>{const k=P(t.u).km;return k==null?Infinity:k};
    if(L)r=r.slice().sort((a,b)=>(b.boosted-a.boosted)||(km(a)-km(b)));
    let g="",n=0;
    r.forEach(t=>{if(L&&!t.boosted){const k=km(t);const lbl=k<=5?"Near you":k<=15?"In your area":k<Infinity?"Farther away":"Distance unknown";if(lbl!==g){g=lbl;box.appendChild(el("div","mut grp",lbl))}}
      box.appendChild(card(t));n++;if(n%6===0){const ad=adBlock();if(ad)box.appendChild(ad)}});
    markSeen(r.map(t=>t.u+"/"+t.chain));
    if(!r.length){const e=el("div","card empty");
      if(!S.traders.length){e.appendChild(el("b","","No items here yet"));
        e.appendChild(el("p","mut","List something to start your chain, then invite friends so you have someone to trade with."));
        e.appendChild(row(btn("pill",ME().chains.length?"Invite friends":"Start my chain",()=>{if(!ME().chains.length){goPage("chain");return}share()})))}
      else e.appendChild(el("p","mut","Nothing matches. Try another word or category."));
      box.appendChild(e)}}
  list()}
/** Opens the phone's share sheet, or copies the link where there isn't one. */
async function shareLink(title,text,url,copied){
  try{if(navigator.share){await navigator.share({title:title,text:text,url:url});return}await navigator.clipboard.writeText(text+" "+url);toast(copied)}
  catch(e){if(e&&e.name!=="AbortError")prompt("Copy this link:",url)}}
function inviteUrl(){return location.origin+"/?invite="+encodeURIComponent(ME().name)}
function share(){shareLink("clipup","Join me on clipup: trade a red paper clip up to something big.",inviteUrl(),"Invite link copied. Paste it to your friends.")}
function shareItem(u,chain,item){const owner=u==="you"||u===ME().name?ME().name:u;
  shareLink(item+" on clipup",(owner===ME().name?"I'm trading my "+item+" on clipup. Make me an offer!":"Look what's up for trade on clipup: "+item+"."),
    location.origin+"/item/"+encodeURIComponent(owner)+"/"+encodeURIComponent(chain)+"?invite="+encodeURIComponent(ME().name),"Link copied. Paste it anywhere.")}
function inviteModal(){const iv=ME().invite;modal(s=>{
  s.appendChild(el("h2","","Invite friends, get free boosts"));
  s.appendChild(el("p","mut","Share your link. A friend counts once they confirm their email and list an item."));
  const ul=el("ul","lp-list");[iv.first+" friends: 1 free boost",iv.second+" friends: 3 more free boosts"].forEach(t=>ul.appendChild(el("li","",t)));s.appendChild(ul);
  const goal=iv.count<iv.first?iv.first:iv.second;const bar=el("div","bar");const fill=el("span");fill.style.width=Math.min(100,iv.count/goal*100)+"%";bar.appendChild(fill);s.appendChild(bar);
  s.appendChild(el("p","mut",iv.count>=iv.second?iv.count+" friends joined. You've earned every invite boost. Thank you!":iv.count+" of "+goal+" friends joined"));
  const lk=el("input","f");lk.readOnly=true;lk.value=inviteUrl();lk.setAttribute("aria-label","Your invite link");lk.style.cssText="width:100%;margin-top:8px";lk.onclick=()=>lk.select();s.appendChild(lk);
  s.appendChild(row(btn("pill","Share invite link",share),btn("pill g","Close",closeM)))})}
const SOC={instagram:["Instagram","https://instagram.com/"],tiktok:["TikTok","https://www.tiktok.com/@"],facebook:["Facebook","https://www.facebook.com/"],youtube:["YouTube","https://www.youtube.com/@"],x:["X","https://x.com/"]};
const SOCI={instagram:'<rect x="3" y="3" width="18" height="18" rx="5"/><circle cx="12" cy="12" r="4"/><circle cx="17.5" cy="6.5" r="1" fill="currentColor"/>',
  tiktok:'<path d="M14 3v11.5a3.5 3.5 0 1 1-3.5-3.5"/><path d="M14 3c.5 2.5 2.2 4 5 4.2"/>',
  facebook:'<path d="M15 3h-2.5A3.5 3.5 0 0 0 9 6.5V21"/><path d="M6 11h8"/>',
  youtube:'<rect x="2.5" y="5.5" width="19" height="13" rx="4"/><path d="M10 9.5v5l4.5-2.5z" fill="currentColor"/>',
  x:'<path d="M4 4l16 16M20 4L4 20"/>'};
function socialRow(so){if(!so)return null;const keys=Object.keys(SOC).filter(k=>so[k]);if(!keys.length)return null;const w=el("div","socials");
  keys.forEach(k=>{const a=document.createElement("a");a.className="soc";a.href=SOC[k][1]+encodeURIComponent(so[k]);a.target="_blank";a.rel="noopener nofollow ugc";a.title=SOC[k][0]+": "+so[k];a.setAttribute("aria-label",SOC[k][0]+": "+so[k]);
    a.innerHTML='<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+SOCI[k]+'</svg>';w.appendChild(a)});return w}

/* ---------- profiles ---------- */
function profileModal(u){const p=P(u);
  modal(s=>{
    const h=el("div","hd");h.appendChild(av(p.n,p.photo,true));const w=el("div");const nm=el("div","pname");nm.appendChild(el("b","",p.n));
    if(p.v)nm.appendChild(el("span","vbadge"," Verified"));if(p.plan)nm.appendChild(el("span","tag plan "+p.plan,planName(p.plan)));w.appendChild(nm);
    w.appendChild(el("div","mut",timeOn(p)+(p.place?" · "+p.place:"")));h.appendChild(w);s.appendChild(h);
    const sr=socialRow(p.socials);if(sr)s.appendChild(sr);
    const g=el("div","stats");const stat=(a,b2)=>{const d=el("div");d.appendChild(el("b","",a));d.appendChild(el("span","mut",b2));g.appendChild(d)};
    stat(p.t,"completed trades");stat(p.t+p.c?Math.round(p.t/(p.t+p.c)*100)+"%":"–","finished");stat(p.rc?p.r.toFixed(1)+" ★":"–",p.rc+(p.rc===1?" review":" reviews"));s.appendChild(g);
    s.appendChild(el("div","mut",p.c?p.c+" cancelled "+(p.c===1?"trade":"trades"):"No cancelled trades"));
    if(p.items&&p.items.length){const ih=el("b","","Trading now");ih.style.cssText="display:block;margin-top:14px";s.appendChild(ih);
      const st=el("div","strip left");p.items.forEach(it=>{const d=el("div","mini-item");if(it.photo)d.appendChild(img(it.photo,it.item,"sq"));d.appendChild(el("span","mut",it.item));st.appendChild(d)});s.appendChild(st)}
    const rh=el("b","","Reviews");rh.style.cssText="display:block;margin-top:14px";s.appendChild(rh);
    if(!p.rv.length)s.appendChild(el("p","mut","No reviews yet. They show up after completed trades."));
    p.rv.forEach(x=>{const d=el("div","rv");d.appendChild(el("b","",x[0]+"  "+"★".repeat(x[2])+"☆".repeat(5-x[2])));if(x[1])d.appendChild(el("div","mut",x[1]));s.appendChild(d)});
    s.appendChild(row(p.me?btn("pill g","Edit profile photo",avatarModal):null,btn("pill g","Close",closeM)))})}
function avatarModal(){let cropper=null;
  modal(s=>{s.appendChild(el("h2","","Profile photo"));s.appendChild(el("p","mut","Pick a photo, then drag to choose what shows in the circle."));
    const stage=el("div","cropstage");const im=el("img");im.alt="";stage.appendChild(im);stage.hidden=true;
    const pick=el("label","pick");const t=el("span","","Choose a photo");const i=el("input");i.type="file";i.accept="image/*";i.hidden=true;pick.append(t,i);s.append(pick,stage);
    i.onchange=()=>{const f=i.files[0];if(!f)return;if(!/^image\//.test(f.type)){toast("Pick a photo (JPG or PNG)");return}
      const r=new FileReader();r.onload=()=>{im.src=r.result;stage.hidden=false;t.textContent="Choose another photo";
        Promise.all([loadScript("/assets/lib/cropper.min.js"),loadCss("/assets/lib/cropper.min.css")]).then(()=>{if(cropper)cropper.destroy();cropper=new Cropper(im,{aspectRatio:1,viewMode:1,dragMode:"move",autoCropArea:1,background:false})}).catch(()=>toast("The cropper couldn't load"))};r.readAsDataURL(f)};
    const save=btn("pill","Save",()=>{if(!cropper){toast("Choose a photo first");return}const c=cropper.getCroppedCanvas({width:400,height:400});
      photoCheck(c).then(ok=>{if(ok)doA("avatar",{photo:c.toDataURL("image/jpeg",.85)},"Profile photo saved",closeM)})});
    s.appendChild(row(save,ME().photo?btn("pill g","Remove photo",()=>doA("avatar",{photo:""},"Photo removed",closeM)):null,btn("pill g","Cancel",closeM)))})}
function loadCss(href){return new Promise(ok=>{if(document.querySelector('link[href="'+href+'"]')){ok();return}const l=document.createElement("link");l.rel="stylesheet";l.href=href;l.onload=ok;l.onerror=ok;document.head.appendChild(l)})}
function rateModal(o,thenUpdate){let st=5;
  const after=()=>{closeM();if(thenUpdate)newItemModal(o.myChain)};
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
  const live=liveChains();
  if(!ME().chains.length){toast("Add an item on My chain first");goPage("chain");return}
  if(!live.length){toast("None of your items is listed. Resume trading on My chain first.");goPage("chain");return}
  let pick=live[0];
  modal(s=>{
    s.appendChild(el("h2","","Offer a trade to "+t.u));s.appendChild(infoLine(t.u));s.appendChild(locLine(P(t.u)));
    const sw=el("div");const draw=()=>{sw.textContent="";sw.appendChild(swapRow(curItem(pick).photo,curItem(pick).item,t.photo,t.item,"You give","You get"))};
    if(live.length>1){const sel=el("select");sel.style.cssText="width:100%;margin-top:8px";sel.setAttribute("aria-label","Which of your items");live.forEach(c=>sel.appendChild(new Option("Offer my "+curItem(c).item,c.id)));sel.onchange=()=>{pick=chainById(sel.value);draw()};s.appendChild(sel)}
    draw();s.appendChild(sw);
    const msg=field("text","Message","Message",200);msg.value="Fair swap?";s.appendChild(msg);
    s.appendChild(row(btn("pill","Send offer",()=>doA("offer",{to:t.u,toChain:t.chain,fromChain:pick.id,msg:msg.value},"Offer sent to "+t.u,closeM)),btn("pill g","Cancel",closeM)))})}
function delOffer(o){modal(s=>{s.appendChild(el("h2","","Remove this offer?"));
  const act=o.status==="pending"?(o.dir==="out"?"This withdraws your offer and removes it from your list.":"This declines the offer and removes it from your list."):(o.status==="accepted"?"This cancels the trade and removes it from your list. A cancelled trade counts on your profile.":"It will be removed from your list.");
  s.appendChild(el("p","mut",act));
  s.appendChild(row(btn("pill","Remove",()=>offA(o.id,"remove",{},"Offer removed",closeM)),btn("pill g","Keep it",closeM)))})}
const STATUS={pending:"waiting",accepted:"accepted",declined:"declined",withdrawn:"withdrawn",cancelled:"cancelled",closed:"closed",done:"completed"};
function offers(m){
  m.appendChild(el("h2","","Offers"));
  pushAsk(m);
  const list=(S.offers||[]);
  if(!list.length){const e=el("div","card empty");e.appendChild(el("p","mut","No offers yet. Browse Discover and offer a trade."));e.appendChild(btn("pill","Go to Discover",()=>goPage("discover")));m.appendChild(e);return}
  const open=list.filter(o=>o.status==="pending"||o.status==="accepted"),past=list.filter(o=>!(o.status==="pending"||o.status==="accepted"));
  const section=(title,arr)=>{if(!arr.length)return;m.appendChild(el("div","mut grp",title));arr.forEach(o=>m.appendChild(offerCard(o)))};
  section("Open",open);section("Earlier",past)}
function offerCard(o){
    const c=el("div","card");const h=who(o.who);const tg=el("span","tag "+o.status,STATUS[o.status]||o.status);tg.style.marginLeft="auto";h.appendChild(tg);c.appendChild(h);
    c.appendChild(el("div","mut",o.dir==="in"?"Offered you a trade":"You sent an offer"));
    c.appendChild(swapRow(o.myPhoto,o.myItem,o.theirPhoto,o.theirItem,"Yours","Theirs"));
    c.appendChild(locLine(P(o.who)));
    c.appendChild(el("p","mut","“"+o.msg+"”"));
    if(o.meet)c.appendChild(el("div","mut loc meet",o.meet.place+" · "+o.meet.when+" · "+o.meet.status));
    if(o.status==="accepted"&&o.myDone)c.appendChild(el("p","dsc","You marked the swap as done. Waiting for "+o.who+" to confirm."));
    if(o.status==="accepted"&&o.theirDone&&!o.myDone)c.appendChild(el("p","dsc",o.who+" marked the swap as done. Confirm when you have the item."));
    const r=el("div","row");
    if(o.status==="pending"&&o.dir==="in"){r.appendChild(btn("pill ok","Accept",()=>offA(o.id,"accept",{},"Trade accepted. Arrange a meetup next.")));r.appendChild(btn("pill g","Decline",()=>offA(o.id,"decline",{},"Offer declined")))}
    if(o.status==="accepted"){r.appendChild(btn("pill","Message & meetup",()=>room(o.id)));if(!o.myDone)r.appendChild(btn("pill g","Complete trade",()=>complete(o)))}
    if(o.status==="done"){r.appendChild(btn("pill g","Messages",()=>room(o.id)));if(o.canReview)r.appendChild(btn("pill ok","Rate this trade",()=>rateModal(o,false)))}
    if(o.dir==="out"&&o.status==="pending")r.appendChild(btn("pill g","Cancel offer",()=>offA(o.id,"withdraw",{},"Offer cancelled")));
    if(o.status==="accepted")r.appendChild(btn("pill g","Cancel trade",()=>offA(o.id,"cancel",{},"Trade cancelled. Your item is still yours.")));
    r.appendChild(btn("pill g","Remove",()=>delOffer(o)));r.appendChild(btn("pill g","Report",()=>reportModal(o.who,o.theirChain,o.theirItem)));c.appendChild(r);return c}
function complete(o){
  modal(s=>{s.appendChild(el("h2","","Before you swap"));s.appendChild(el("p","mut","Tick each one to finish the trade. "+o.who+" confirms on their side too."));
    const p=P(o.who);if(p.place)s.appendChild(el("p","mut","They are in "+p.place+(p.km!=null?", about "+p.km.toFixed(1)+" km away":"")+". Pick a public place that suits you both."));
    if(o.meet)s.appendChild(el("p","dsc","Meetup: "+o.meet.place+" · "+o.meet.when+(o.meet.status==="confirmed"?" (confirmed)":" (not confirmed yet)")));else s.appendChild(btn("pill g","Arrange meetup first",()=>room(o.id)));
    const ck=[];["We will meet in a public place","I will check the item first","We both agree it is a fair swap"].forEach(t=>{const l=el("label");const i=el("input");i.type="checkbox";i.onchange=()=>{fin.disabled=!ck.every(x=>x.checked)};ck.push(i);l.append(i,document.createTextNode(t));s.appendChild(l)});
    const fin=btn("pill ok","Trade done",()=>offA(o.id,"complete",{},null,()=>{const o2=findOffer(o.id);
      if(o2&&o2.status==="done"){closeM();toast("Chain moved up: "+o.theirItem);goPage("chain");rateModal(o2,true)}
      else{closeM();toast("Marked as done. Waiting for "+o.who+" to confirm.")}}));fin.disabled=true;
    s.appendChild(row(fin,btn("pill g","Not yet",closeM),btn("pill g","Cancel trade",()=>offA(o.id,"cancel",{},"Trade cancelled. Your item is still yours.",closeM))))})}
const PLACES=["Cafe","Shopping mall","Library","Busy park","Restaurant","Other public place"];
function room(id,bot,keep){
  const o=findOffer(id);if(!o)return;
  const old=$("chatIn"),oldVal=old?old.value:"",hadFocus=old&&document.activeElement===old;
  if(keep&&curRoom!==id)return;
  modal(s=>{
    s.appendChild(el("h2","","Trade with "+o.who));s.appendChild(infoLine(o.who));
    s.appendChild(locLine(P(o.who)));
    s.appendChild(swapRow(o.myPhoto,o.myItem,o.theirPhoto,o.theirItem,"Yours","Theirs"));
    if(o.myRestricted)s.appendChild(el("p","dsc","Restricted item: trade in person, in a busy public place, in daylight."));
    if(o.status==="accepted"){
      s.appendChild(el("b","","Meetup"));
      if(o.meet){const mp=el("p","dsc","Meetup: "+o.meet.place+" · "+o.meet.when);const tg=el("span","tag "+o.meet.status,o.meet.status);tg.style.marginLeft="8px";mp.appendChild(tg);s.appendChild(mp);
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
function delListing(c){const cu=curItem(c);const k=c.curIdx;modal(s=>{s.appendChild(el("h2","","Delete "+cu.item+"?"));s.appendChild(el("p","dsc","Use this only for a listing you made by mistake. If you like this item and want to keep it, use Keep this item in the chain below."));
  s.appendChild(el("p","mut",k>0?"This removes the last item and takes this chain back one step. Open offers for it are closed.":"This removes the item and its whole chain. Open offers for it are closed."));
  s.appendChild(row(btn("pill","Delete listing",()=>doA("delete",{chain:c.id},"Listing deleted",closeM)),btn("pill g","Keep it",closeM)))})}
function newItemModal(chainId){const c=chainById(chainId);if(!c||!c.active)return;const cu=curItem(c);const st={photos:photosOf(cu).slice()};
  modal(s=>{s.appendChild(el("h2","","Update your listing"));
    s.appendChild(el("p","mut","You now have "+cu.item+". Add your own photo and description so traders see the item exactly as you hold it."));
    s.appendChild(pfm(st));const cs=catSel(cu.cat);s.appendChild(cs);const ds=descBox();ds.value=cu.desc||"";s.appendChild(ds);
    const wi=field("text","What are you looking for next?","Looking for next",60);s.appendChild(wi);
    s.appendChild(row(btn("pill","Save listing",()=>gate(cu.item,ds.value.trim()+" "+wi.value.trim(),ok=>{if(!st.photos.length){toast("Add at least one photo");return}doA("edit",{chain:c.id,cat:cs.value,desc:ds.value.trim(),photos:st.photos,want:wi.value.trim(),restrictedOk:ok},"Listing updated",closeM)})),btn("pill g","Later",closeM)))})}
function editModal(c){const cu=curItem(c);const o={photos:photosOf(cu).slice()};
  modal(s=>{s.appendChild(el("h2","","Details for "+cu.item));s.appendChild(pfm(o));const cs=catSel(cu.cat);s.appendChild(cs);const ds=descBox();ds.value=cu.desc||"";s.appendChild(ds);
    s.appendChild(row(btn("pill","Save",()=>gate(cu.item,ds.value.trim(),ok=>{if(!o.photos.length){toast("Keep at least one photo");return}doA("edit",{chain:c.id,cat:cs.value,desc:ds.value.trim(),photos:o.photos,restrictedOk:ok},"Saved",closeM)})),btn("pill g","Cancel",closeM)))})}
function outsideModal(c){modal(s=>{s.appendChild(el("h2","","Swapped outside clipup?"));
  s.appendChild(el("p","mut","Add the item you got for your "+curItem(c).item+". Your chain moves up one step, just like a trade on clipup."));
  s.appendChild(itemForm("outside",closeM,c.id))})}
function pauseModal(c){
  if(!c.listed){doA("resume",{chain:c.id},"Trading resumed");return}
  modal(s=>{s.appendChild(el("h2","","Pause trading for "+curItem(c).item+"?"));s.appendChild(el("p","mut","It will be hidden from Discover and open offers will be closed. You can resume trading any time."));
    s.appendChild(row(btn("pill","Pause trading",()=>doA("pause",{chain:c.id},"Trading paused",closeM)),btn("pill g","Cancel",closeM)))})}
function keepModal(c){const x=curItem(c);
  modal(s=>{s.appendChild(el("h2","","Keep "+x.item+"?"));
    s.appendChild(el("p","mut","This finishes the chain with "+x.item+". The listing is hidden, open offers are closed, and a space frees up for a new item."));
    s.appendChild(row(btn("pill ok","Keep it",()=>doA("keep",{chain:c.id,index:c.curIdx},"Deal done. You kept "+x.item,closeM)),btn("pill g","Cancel",closeM)))})}
/** The form for a new item: "start" (new chain) or "outside" (a swap done elsewhere). */
function itemForm(kind,done,chainId){
  const box=el("div");const ph={photos:[]};
  box.appendChild(pfm(ph));
  const it=field("text",kind==="start"?"What is it? e.g. a red paper clip":"What did you get? e.g. camp stove","Item name",60);box.appendChild(it);
  let g=null;
  if(kind==="start"){g=field("text","Your goal, e.g. a bike (optional)","Goal",60);box.appendChild(g)}
  const cs=catSel();box.appendChild(cs);const ds=descBox();box.appendChild(ds);
  let whoF=null,lk=null;
  if(kind==="outside"){const dt=document.createElement("details");dt.style.marginTop="10px";const sm=document.createElement("summary");sm.textContent="More details (optional): who you traded with, link to your video";dt.appendChild(sm);
    whoF=field("text","From whom?","From whom",40);lk=field("url","Link to your TikTok, Instagram or YouTube","Video link",300);dt.append(whoF,lk);box.appendChild(dt)}
  box.appendChild(el("p","mut","Every item needs a real photo. No adult items, firearms, drugs or illegal goods."));
  const submit=btn("pill",kind==="start"?"Start trading":"Add item",()=>{
    if(!ph.photos.length){toast("Add a photo of your item first");return}
    if(!it.value.trim()){toast("Give your item a name");return}
    gate(it.value.trim()+(g?" "+g.value.trim():""),ds.value.trim(),ok=>{
      const body={item:it.value.trim(),cat:cs.value,desc:ds.value.trim(),photos:ph.photos,restrictedOk:ok};
      if(kind==="start"){body.goal=g.value.trim();doA("start",body,"Your item is listed!",done)}
      else{body.chain=chainId;body.who=whoF.value.trim();body.link=lk.value.trim();doA("outside",body,"Chain moved up!",done)}})});
  submit.style.marginTop="12px";box.appendChild(submit);return box}
function chainCard(c,me){
  const card=el("div","card"+(c.hidden?" hiddencard":""));const cu=curItem(c);
  card.appendChild(who(me.name));
  const meta=el("div","mut chainmeta","Trade "+(c.items.length-1)+(c.goal?" · Goal: "+c.goal:""));card.appendChild(meta);
  const tags=el("div","tags");
  if(!c.active)tags.appendChild(el("span","tag done","Finished"));
  else if(c.hidden)tags.appendChild(el("span","tag warn","Hidden"));
  else if(!c.listed)tags.appendChild(el("span","tag pending","Paused"));
  else tags.appendChild(el("span","tag accepted","Listed"));
  if(c.boosted)tags.appendChild(el("span","tag boost","Boosted"));
  if(c.views!=null)tags.appendChild(el("span","tag",c.views+(c.views===1?" view":" views")+" · "+c.offers+(c.offers===1?" offer":" offers")));
  card.appendChild(tags);
  if(c.hidden){const hb=el("div","hidbox");hb.appendChild(el("b","","This listing is hidden"));hb.appendChild(el("div","",c.hiddenReason));
    if(!c.appealed)hb.appendChild(btn("pill g","Appeal",()=>confirmModal("Appeal this decision?","An automatic reviewer looks at it again, more carefully. You can appeal once, and the result is final.","Appeal",()=>doA("appeal",{chain:c.id},"Appeal sent. You'll get an email with the result.",closeM))));
    else if(!c.appealDecided)hb.appendChild(el("div","mut","Your appeal is being reviewed."));
    card.appendChild(hb)}
  {const g=gallery(photosOf(cu),cu.item);if(g)card.appendChild(g)}
  const hv=el("div","have");const d=el("div");d.appendChild(el("span","mut",c.active?"You have now":"You kept"));d.appendChild(el("b","",cu.item));hv.appendChild(d);card.appendChild(hv);
  if(cu.desc)card.appendChild(el("p","dsc",cu.desc));
  const tg2=el("div");tg2.appendChild(el("span","tag",cu.cat));if(cu.restricted)tg2.appendChild(el("span","tag warn","Restricted: collectible, in person only"));card.appendChild(tg2);
  card.appendChild(el("div","mut loc",me.loc.label?"Shared from "+me.loc.label:"No location set"));
  if(c.active){
    const r=el("div","row");r.style.marginTop="10px";
    r.append(btn("pill g","Edit photos & details",()=>editModal(c)),btn("pill g","I swapped this outside clipup",()=>outsideModal(c)));
    if(c.listed&&!c.hidden)r.appendChild(btn("pill g","Share",()=>shareItem(me.name,c.id,cu.item)));
    if((me.plan.name==="max"||me.plan.boosts)&&c.listed&&!c.hidden&&!c.boosted)r.appendChild(btn("pill boostbtn",me.plan.boosts?"Boost ("+me.plan.boosts+" left)":"Boost used this month",()=>{if(!me.plan.boosts){toast("Your next free boost arrives next month.");return}confirmModal("Boost "+cu.item+"?","It shows first on Discover for 24 hours.","Boost",()=>doA("boost",{chain:c.id},"Boosted for 24 hours",closeM))}));
    card.appendChild(r);
    const wr=el("div","row");wr.style.marginTop="10px";const wi=el("input","f");wi.placeholder="What are you looking for?";wi.value=c.want;wi.maxLength=60;wi.setAttribute("aria-label","Looking for");
    wi.onchange=()=>{const v=wi.value.trim();const bn=banned(v);if(bn){toast(bn);wi.value=c.want;return}doA("want",{chain:c.id,want:v},"Updated")};wr.appendChild(wi);card.appendChild(wr);
    if(!c.hidden)card.appendChild(row(btn(c.listed?"pill g":"pill ok",c.listed?"Pause trading":"Resume trading",()=>pauseModal(c)),btn("pill g","Delete my listing",()=>delListing(c))));
    else card.appendChild(row(btn("pill g","Delete my listing",()=>delListing(c))))}
  // the chain's history
  const dt=document.createElement("details");dt.className="hist";dt.open=c.items.length<=4;const sm=document.createElement("summary");sm.textContent="The chain ("+c.items.length+(c.items.length===1?" item)":" items)");dt.appendChild(sm);
  c.items.forEach((x,k)=>{const s=el("div","step");if(x.photo)s.appendChild(img(x.photo,x.item,"thumb"));else s.appendChild(el("div","thumb ph0","•"));const dd=el("div");dd.appendChild(el("b","",x.item));if(x.desc)dd.appendChild(el("div","dsc",x.desc));
    dd.appendChild(el("div","mut",k===0?"Starting item":(x.who?"Traded with "+x.who:"Swap "+k)));
    if(safeUrl(x.link)){const a=el("a","","▶ Watch this trade");a.href=x.link;a.target="_blank";a.rel="noopener noreferrer";dd.appendChild(a)}
    if(c.done===k)dd.appendChild(el("span","tag","Kept ✓"));
    else if(k===c.items.length-1&&c.active&&!c.hidden){const kb=btn("pill g","Keep this item",()=>keepModal(c));kb.style.cssText="padding:5px 12px;font-size:.8rem;margin-top:6px";dd.appendChild(kb)}
    s.appendChild(dd);dt.appendChild(s)});
  card.appendChild(dt);
  // share
  const upTo=c.items.slice(0,c.curIdx+1);
  if(upTo.length>1||c.active){const sh=el("div","share");sh.appendChild(el("b","",me.name+"'s trade-up chain"));
    const strip=el("div","strip");upTo.forEach((x,i)=>{if(i)strip.appendChild(el("span","","→"));strip.appendChild(x.photo?img(x.photo,x.item,"sq"):el("span","",x.item))});sh.appendChild(strip);
    sh.appendChild(el("div","p2",upTo.map(x=>x.item).join(" → ")));
    sh.appendChild(el("div","",(upTo.length-1)+" trades"+(c.goal?" · heading for "+c.goal:"")));
    card.appendChild(sh);
    const cp=btn("pill g","Copy caption",async()=>{const t="My red paper clip chain: "+upTo.map(x=>x.item).join(" → ")+(c.goal?" | Goal: "+c.goal:"")+" #redpaperclip "+location.origin;
      try{await navigator.clipboard.writeText(t);toast("Caption copied")}catch(e){toast("Copy not available here. Screenshot the card instead.")}});cp.style.marginTop="10px";card.appendChild(cp)}
  return card}
function myChain(m){
  const me=ME(),pl=me.plan;
  {const iv=me.invite;const ic=el("div","card invitecard");const tx=el("div");tx.appendChild(el("b","","Invite friends, get free boosts"));
    tx.appendChild(el("div","mut",iv.count>=iv.second?iv.count+" friends joined. Thank you!":iv.count+" of "+(iv.count<iv.first?iv.first:iv.second)+" friends joined"));
    ic.append(tx,btn("pill g","Invite",inviteModal));m.appendChild(ic)}
  // Add a new item
  const acc=el("div","card");acc.appendChild(el("h2","","Add a new item to trade"));
  const room=pl.active<pl.limit,oneItem="You can trade "+pl.limit+(pl.limit===1?" item":" items")+" at a time. Keep or delete one to add another.";
  acc.appendChild(el("p","mut",(paidOn()?planName(pl.name)+" plan · ":"")+pl.active+" of "+pl.limit+(pl.limit===1?" item":" items")+" in use"));
  const ac=itemForm("start",null);ac.hidden=true;
  const addB=btn("pill"+(room?"":" disabled"),"Add a new item",()=>{if(!room){toast(!paidOn()?oneItem:pl.limit===1?"You can trade 1 item at a time on Free. Keep or delete your item, or upgrade to Pro for 3.":"You've reached your plan's limit. Keep or delete an item"+(pl.name!=="max"?", or upgrade":"")+".");return}ac.hidden=!ac.hidden});
  addB.setAttribute("aria-disabled",String(!room));acc.appendChild(addB);
  if(!room){acc.appendChild(el("p","mut",!paidOn()?oneItem:pl.limit===1?"You can trade 1 item at a time on Free. Keep or delete your item, or upgrade to Pro for 3.":"You're using all "+pl.limit+" spaces on "+planName(pl.name)+". Keep or delete an item to add another."));
    if(paidOn()&&pl.name!=="max")acc.appendChild(btn("lnk","See plans →",()=>goPage("plans")))}
  acc.appendChild(ac);m.appendChild(acc);
  if(!me.chains.length){const e=el("div","card empty");e.appendChild(el("b","","No items yet"));e.appendChild(el("p","mut","Add your first item above to start a trade-up chain."));m.appendChild(e);return}
  me.chains.forEach(c=>m.appendChild(chainCard(c,me)));
  const ad=adBlock();if(ad)m.appendChild(ad)}

/* ---------- Settings (private: only you see it) ---------- */
function settings(m){const me=ME();
  m.appendChild(el("h2","","Settings"));m.appendChild(el("p","mut","Only you can see this page."));
  const sec=(title,build)=>{const c=el("div","card set");c.appendChild(el("h3","",title));build(c);m.appendChild(c)};
  sec("Profile photo",c=>{const h=el("div","hd");h.appendChild(av(me.name,me.photo,true));const w=el("div");w.appendChild(el("b","",me.name));w.appendChild(el("div","mut",me.photo?"Your photo shows on your listings and profile.":"Showing your coloured letter."));h.appendChild(w);c.appendChild(h);
    c.appendChild(row(btn("pill g",me.photo?"Change photo":"Add a photo",avatarModal),btn("pill g","View my profile",()=>profileModal("you"))))});
  sec("Username",c=>{c.appendChild(el("p","","@"+me.name));
    if(me.renameAfter>0){c.appendChild(el("p","mut","You can change your username once every 30 days. Next change: "+new Date(me.renameAfter).toLocaleDateString()+"."));return}
    c.appendChild(el("p","mut","You can change it once every 30 days. Your old name stays reserved for you for 30 days, and your trades, reviews and chats move to the new name."));
    const n=field("text","New username","New username",20);n.autocomplete="off";n.style.cssText="width:100%;margin-top:4px";c.appendChild(n);
    c.appendChild(row(btn("pill g","Change username",()=>{const v=n.value.trim().toLowerCase();if(!v||v===me.name){toast("Type a new username");return}
      confirmModal("Change to @"+v+"?","You won't be able to change it again for 30 days. You'll stay signed in here; other devices will need to sign in again.","Change",()=>doA("username",{name:v},"Username changed to @"+v,closeM))})))});
  sec("Social links",c=>{c.appendChild(el("p","mut","Shown on your profile so traders can see you're a real person. Only these sites; no phone numbers."));
    const so=me.socials||{};const ins={};
    Object.keys(SOC).forEach(k=>{const i=field("text","@username","Your "+SOC[k][0]+" username",200);i.value=so[k]?"@"+so[k]:"";i.autocomplete="off";ins[k]=i;
      const l=el("label","socfield");l.append(el("span","",SOC[k][0]),i);c.appendChild(l)});
    c.appendChild(row(btn("pill g","Save social links",()=>{const b={};Object.keys(ins).forEach(k=>b[k]=ins[k].value.trim());doA("socials",b,"Social links saved")})))});
  sec("Email",c=>{const e=el("div");e.appendChild(el("span","",me.email+" "));e.appendChild(el("span","tag "+(me.emailVerified?"accepted":"pending"),me.emailVerified?"confirmed":"not confirmed"));c.appendChild(e);
    if(!me.emailVerified)c.appendChild(el("p","mut","Confirm your email so clipup can send you offer alerts and help you reset your password."));
    c.appendChild(row(!me.emailVerified?btn("pill g","Resend confirmation",()=>doA("resendVerify",{},"Sent. Check your inbox and spam folder.")):null,me.hasPassword?btn("pill g","Change email",emailModal):null))});
  sec("Location",c=>{c.appendChild(el("p","mut",me.loc.label?me.loc.label+(me.loc.lat!=null?" (exact distances on)":""):"No location set. Traders near you show first once you add one."));
    locForm(c,null);if(me.loc.label)c.appendChild(row(btn("pill g","Remove my location",()=>doA("location",{label:""},"Location removed"))))});
  sec("Notifications",c=>{const t=el("label");const cb=el("input");cb.type="checkbox";cb.checked=me.emailOffers;cb.onchange=()=>doA("settings",{emailOffers:cb.checked},cb.checked?"Offer emails on":"Offer emails off");
    t.append(cb,document.createTextNode(" Email me when I get an offer or one is accepted"));c.appendChild(t);
    if(!me.emailVerified)c.appendChild(el("div","mut","Emails are sent once your email is confirmed."));
    if(me.pushKey){const pr=el("div","pushbox");c.appendChild(pr);paintPush(pr)}});
  if(paidOn()||me.id.verified)sec("Verification",c=>{const id=me.id;
    if(id.verified){c.appendChild(el("p","","You're verified. The badge shows on your profile and listings."));return}
    c.appendChild(el("p","mut","Get the Verified badge by checking your ID card and a selfie. It costs $1.99 once and includes one free retry. Your ID photo isn't stored by clipup."));
    if(id.status==="In Progress"||id.status==="In Review")c.appendChild(el("p","dsc","Your ID check is "+(id.status==="In Review"?"being reviewed":"in progress")+"."));
    if(id.status==="Declined")c.appendChild(el("p","dsc","Your last ID check didn't pass."+(id.credits?" You have a free retry.":"")));
    if(!S.services.ids){c.appendChild(el("p","mut","ID checks are coming soon."));return}
    if(id.credits>0)c.appendChild(row(btn("pill ok","Start ID check",()=>api("/api/id/start",{}).then(j=>{location.href=j.url}).catch(e=>toast(e.message))),
      (id.status==="In Progress"||id.status==="In Review")?btn("pill g","Check my status",()=>api("/api/id/refresh",{}).then(j=>{setState(j);toast(j.me.id.verified?"You're verified.":"Status: "+(j.me.id.status||"waiting"))}).catch(e=>toast(e.message))):null));
    else{c.appendChild(row(btn("pill","Get verified ($1.99)",()=>checkout("idcheck"))));c.appendChild(agree("By paying, you agree to the ",[["Terms","/terms"],["Refund Policy","/refunds"]]))}});
  if(paidOn()||me.plan.name!=="free")sec("Plan",c=>{const pl=me.plan;
    c.appendChild(el("p","",planName(pl.name)+" plan"+(pl.name!=="free"?" · "+(pl.interval==="year"?"yearly":"monthly")+" · "+(pl.cancelling?"ends ":"renews ")+new Date(pl.until-86400000).toLocaleDateString():"")));
    c.appendChild(el("p","mut",pl.active+" of "+pl.limit+(pl.limit===1?" item":" items")+" in use"));
    c.appendChild(row(btn("pill",pl.name==="free"?"See Pro and Max":"See plans",()=>goPage("plans")),pl.manage?btn("pill g","Manage or cancel plan",()=>api("/api/plan/manage",{}).then(j=>{location.href=j.url}).catch(e=>toast(e.message))):pl.cancel?btn("pill g","Cancel plan",cancelPlanModal):null))});
  sec("Security",c=>{c.appendChild(el("p","mut",(me.google?"Signed in with Google. ":"")+(me.hasPassword?"You have a password.":"No password set.")));
    c.appendChild(row(btn("pill g",me.hasPassword?"Change password":"Set a password",passwordModal)))});
  sec("Account",c=>{c.appendChild(row(btn("pill g","Log out",logout),btn("pill g danger","Delete account",deleteModal)))})}
function logout(){pushQuietOff().then(()=>api("/api/logout",{})).then(j=>{closeM();authMode="signin";page="discover";setState(j);toast("Logged out")}).catch(e=>toast(e.message))}
function emailModal(){modal(s=>{s.appendChild(el("h2","","Change email"));
  const e=field("email","New email","New email",120);e.value=ME().email;const p=field("password","Your password","Your password");p.autocomplete="current-password";s.append(e,p);
  s.appendChild(row(btn("pill","Save",()=>doA("email",{email:e.value.trim(),password:p.value},"Saved. We sent a confirmation link to your new email.",closeM)),btn("pill g","Cancel",closeM)))})}
function passwordModal(){const has=ME().hasPassword;modal(s=>{s.appendChild(el("h2","",has?"Change password":"Set a password"));
  const p=field("password","Current password","Current password");p.autocomplete="current-password";
  const n=field("password","New password ("+MIN_PW+"+ characters)","New password");n.autocomplete="new-password";if(has)s.appendChild(p);s.appendChild(n);
  s.appendChild(el("p","mut","Other devices where you're signed in will be signed out."));
  s.appendChild(row(btn("pill","Save",()=>{if(n.value.length<MIN_PW){toast("Use at least "+MIN_PW+" characters");return}doA("password",{password:p.value,newPassword:n.value},"Password saved",closeM)}),btn("pill g","Cancel",closeM)))})}
function deleteModal(){const has=ME().hasPassword;modal(s=>{s.appendChild(el("h2","","Delete your account?"));
  s.appendChild(el("p","mut","This removes your profile, chains and listings for good. Open offers are closed. Past trades still show your name to the people you traded with. "+(ME().plan.name!=="free"?"If you have a paid plan, cancel it first under Plan. ":"")+"This can't be undone."));
  const p=field(has?"password":"text",has?"Type your password to confirm":"Type DELETE to confirm","Confirm");s.appendChild(p);
  s.appendChild(row(btn("pill danger-solid","Delete my account",()=>doA("deleteAccount",has?{password:p.value}:{confirm:p.value.trim()},"Your account was deleted.",closeM)),btn("pill g","Cancel",closeM)))})}
function confirmModal(title,text,yes,fn){modal(s=>{s.appendChild(el("h2","",title));s.appendChild(el("p","mut",text));s.appendChild(row(btn("pill",yes,fn),btn("pill g","Cancel",closeM)))})}

/* ---------- Plans and payments (Paddle) ---------- */
let paddleReady=null;
function paddle(){const cfg=S.services&&S.services.paddle;if(!cfg)return Promise.reject(new Error("Payments are coming soon."));
  if(!paddleReady)paddleReady=loadScript("https://cdn.paddle.com/paddle/v2/paddle.js").then(()=>{
    if(cfg.token.startsWith("test_"))Paddle.Environment.set("sandbox");
    Paddle.Initialize({token:cfg.token,eventCallback:e=>{if(e&&e.name==="checkout.completed"){toast("Payment received. Updating your account…");let n=0;const t=setInterval(()=>{poll();if(++n>10)clearInterval(t)},2000)}}})});
  return paddleReady}
/** Payments are open to this member, through Safepay or Paddle. */
/** Paid features shown at all? Off while clipup is free (PAID_FEATURES). */
function paidOn(){return !!(S.services&&S.services.paid)}
function payOn(){return !!(S.services&&(S.services.safepay||S.services.paddle))}
function safepayGo(product){toast("Opening the payment page…");api("/api/pay/start",{product:product}).then(j=>{location.href=j.url}).catch(e=>toast(e.message))}
function cancelPlanModal(){const pl=ME().plan;confirmModal("Cancel your plan?","It won't renew. You keep "+planName(pl.name)+" until "+new Date(pl.until-86400000).toLocaleDateString()+".","Cancel my plan",
  ()=>api("/api/plan/cancel",{}).then(j=>{closeM();setState(j);toast("Your plan won't renew.")}).catch(e=>toast(e.message)))}
/** Back from Safepay's page (/?paid=1 or /?paid=0). The payment itself is confirmed by Safepay to the server. */
/** On opening clipup: if a payment was started but never confirmed (say the page was closed early), ask once. */
function catchUp(){if(!S.me||!S.me.plan.waiting||!payOn())return;const sum=m=>m.plan.name+m.plan.interval+m.plan.until+"/"+m.id.credits,was=sum(S.me);
  api("/api/pay/check",{}).then(j=>{if(!j.signedIn)return;const got=sum(j.me)!==was;setState(j);if(got)toast("Payment confirmed. Thank you!")}).catch(()=>{})}
let paidBack=false;
function paidReturn(){const p=new URLSearchParams(location.search).get("paid");if(p===null)return;paidBack=true;history.replaceState(null,"",location.pathname);page="settings";
  if(p!=="1"){toast("Payment cancelled. You weren't charged.");return}
  toast("Thanks. Checking your payment…");
  let n=0,before=null;const sum=m=>m.plan.name+m.plan.interval+m.plan.until+"/"+m.id.credits;
  const look=()=>{const last=S.me?sum(S.me):null;if(before===null)before=last;
    api("/api/pay/check",{}).then(j=>{if(!j.signedIn)return;const got=before!==null&&sum(j.me)!==before;if(before===null)before=sum(j.me);setState(j);
      if(got){toast("Payment confirmed. Thank you!");return}
      if(++n<10)setTimeout(look,3000);else if(j.me.plan.name==="free"&&!j.me.id.credits)toast("We're still waiting for Safepay. Your account updates by itself once the payment is confirmed.")}).catch(()=>{if(++n<10)setTimeout(look,3000)})};
  api("/api/state").then(j=>{if(j.signedIn)before=sum(j.me);look()}).catch(look)}
function checkout(product){if(S.services&&S.services.safepay){safepayGo(product);return}
  const cfg=S.services&&S.services.paddle;if(!cfg){toast("Payments are coming soon.");return}
  paddle().then(()=>Paddle.Checkout.open({items:[{priceId:cfg.prices[product],quantity:1}],customer:{email:ME().email},customData:{user:ME().name}})).catch(e=>toast(e.message||"Checkout couldn't open. Try again."))}
function plans(m){const me=ME(),cur=me.plan.name;
  if(!paidOn()){m.appendChild(el("h2","","clipup is free"));m.appendChild(el("p","mut","There is nothing to buy. List an item and start trading."));m.appendChild(row(btn("pill","Go to My chain",()=>goPage("chain"))));return}
  m.appendChild(el("h2","","Plans"));m.appendChild(el("p","mut","Trade more items at once, see who views them, and more."));
  const tg=el("div","seg");const mo=btn(planYearly?"":"on","Monthly",()=>{planYearly=false;render()}),yr=btn(planYearly?"on":"","Yearly · 2 months free",()=>{planYearly=true;render()});tg.append(mo,yr);m.appendChild(tg);
  const grid=el("div","plans");
  const card=(key,title,price,perks,best)=>{const c=el("div","card plancard"+(best?" best":""));if(best)c.appendChild(el("span","tag boost","Best value"));c.appendChild(el("h3","",title));
    const pr=el("div","price");pr.appendChild(el("b","",price));if(key!=="free")pr.appendChild(el("span","mut",planYearly?" / year":" / month"));c.appendChild(pr);
    if(key!=="free"&&planYearly)c.appendChild(el("div","mut",key==="pro"?"$1.67 a month, billed yearly":"$4.17 a month, billed yearly"));
    const ul=el("ul");perks.forEach(p=>ul.appendChild(el("li","",p)));c.appendChild(ul);
    if(cur===key)c.appendChild(el("div","tag accepted","Your plan"));
    else if(key!=="free"&&!payOn()){const b=btn("pill","Coming soon",()=>{});b.disabled=true;c.appendChild(b)}
    else if(key!=="free"){const b=btn("pill",cur==="free"?"Get "+title:"Switch to "+title,()=>{if(cur!=="free"&&me.plan.manage){api("/api/plan/manage",{}).then(j=>{location.href=j.url}).catch(e=>toast(e.message));return}
      const prod=key+(planYearly?"_year":"_month");
      if(cur!=="free"){confirmModal("Switch to "+title+"?","You pay for "+title+" today and it starts right away. Your "+planName(cur)+" plan stops, and unused days aren't refunded automatically.","Continue",()=>{closeM();checkout(prod)});return}
      checkout(prod)});c.appendChild(b)}
    grid.appendChild(c)};
  card("free","Free","$0",["1 item at a time","Ads shown"]);
  card("pro","Pro",planYearly?PRICES.pro_year:PRICES.pro_month,["3 items at once","Item stats: views and offers","Pro badge on your profile"]);
  card("max","Max",planYearly?PRICES.max_year:PRICES.max_month,["No ads","5 items at once","1 free boost every month","Item stats: views and offers","Max badge on your profile"],true);
  m.appendChild(grid);
  m.appendChild(el("p","mut small","Plans renew automatically until you cancel. Cancel any time in Settings; your plan stays until the paid period ends. Every payment has a 30-day money-back guarantee. Free and Pro show ads."+(S.services&&S.services.safepay?" Payments are handled by Safepay."+(S.services.safepay.test?" Test mode: only you can see this, and no real money moves.":""):"")));
  m.appendChild(agree("By paying, you agree to the ",[["Terms","/terms"],["Refund Policy","/refunds"]]));
  if(!payOn())m.appendChild(el("p","dsc","Payments are coming soon."))}

/* ---------- top bar and menu ---------- */
function closeMenu(){$("menu").hidden=true}
function openMenu(){const mn=$("menu");mn.textContent="";
  const it=(t,f)=>{const b=btn("mi",t,()=>{closeMenu();f()});mn.appendChild(b)};
  it("Profile",()=>profileModal("you"));it("Settings",()=>goPage("settings"));if(paidOn())it("Plans",()=>goPage("plans"));it("Invite friends",inviteModal);if(canInstall())it("Install app",installApp);it("Log out",logout);
  mn.hidden=false}
document.addEventListener("click",e=>{if(!$("menu").hidden&&!$("menu").contains(e.target)&&!$("meBtn").contains(e.target))closeMenu()});
function updateBadge(){
  if(!S.signedIn||!S.me)return;
  const n=S.offers.filter(o=>(o.status==="pending"&&o.dir==="in")||(o.status==="accepted"&&!o.myDone)).length;
  const nb=$("n2");nb.textContent="Offers";if(n)nb.appendChild(el("span","bd",n))}
const PAGES={discover:discover,chain:myChain,offers:offers,settings:settings,plans:plans};
function render(){
  const m=$("m");m.textContent="";
  const inApp=S.signedIn&&S.me&&S.me.onboarded;
  $("nav").hidden=!inApp;$("meBtn").hidden=!S.signedIn;
  const showLp=!S.signedIn;$("lpTop").hidden=!showLp;$("lpMore").hidden=!showLp;
  if(S.loading){m.appendChild(el("p","mut","Loading…"));return}
  if(!S.signedIn){if(!$("sh").querySelector("[aria-label='New password']"))closeM();closeMenu();auth(m);return}
  $("meBtn").textContent="";$("meBtn").appendChild(av(S.me.name,S.me.photo));
  if(!S.me.onboarded){onboarding(m);return}
  ["discover","chain","offers"].forEach((p,i)=>$("n"+i).classList.toggle("on",page===p));
  updateBadge();
  (PAGES[page]||discover)(m)}
const toAuth=(mode)=>e=>{e.preventDefault();authMode=mode;render();$("m").scrollIntoView({behavior:"smooth",block:"start"})};
$("lpJoin").onclick=toAuth("signup");$("lpSignin").onclick=toAuth("signin");
["discover","chain","offers"].forEach((p,i)=>$("n"+i).onclick=()=>{goPage(p);api("/api/state").then(j=>{if(page===p)setState(j)}).catch(()=>{})});
$("meBtn").onclick=e=>{e.stopPropagation();if(!S.me||!S.me.onboarded){if(S.me)logout();return}if($("menu").hidden)openMenu();else closeMenu()};
document.addEventListener("visibilitychange",()=>{if(!document.hidden)poll()});
window.addEventListener("hashchange",()=>{handleHash();render()});
/* ---------- install as an app ---------- */
let installEvt=null;
const isStandalone=()=>matchMedia("(display-mode: standalone)").matches||navigator.standalone===true;
const isIOS=()=>/iphone|ipad|ipod/i.test(navigator.userAgent)||(navigator.platform==="MacIntel"&&navigator.maxTouchPoints>1);
function canInstall(){return !isStandalone()&&(installEvt||isIOS())}
function showInstall(){const b=$("lpApp");if(b)b.hidden=!canInstall()}
function installApp(){
  if(installEvt){installEvt.prompt();installEvt.userChoice.then(c=>{if(c.outcome==="accepted"){installEvt=null;showInstall();toast("clipup is on your home screen.")}});return}
  if(isIOS())modal(s=>{s.appendChild(el("h2","","Add clipup to your home screen"));
    const ol=el("ol","lp-steps");["Tap the Share button at the bottom of Safari (the square with an arrow).","Scroll down and tap Add to Home Screen.","Tap Add. clipup now opens like an app."].forEach(t=>ol.appendChild(el("li","",t)));s.appendChild(ol);
    s.appendChild(row(btn("pill","Got it",closeM)))})}
/* invite links: clipup.org/?invite=name */
try{const q=new URLSearchParams(location.search).get("invite");if(q&&/^[a-z0-9._]{3,20}$/i.test(q))localStorage.setItem("clipup_invite",q.toLowerCase())}catch(e){}
let inviteTried=false;
function claimInvite(){if(inviteTried||!S.signedIn||!S.me||!S.me.invite||!S.me.invite.canClaim)return;let by="";try{by=localStorage.getItem("clipup_invite")||""}catch(e){}
  if(!by||by===S.me.name)return;inviteTried=true;api("/api/do/invited",{by:by}).then(()=>{try{localStorage.removeItem("clipup_invite")}catch(e){}}).catch(()=>{})}
window.addEventListener("beforeinstallprompt",e=>{e.preventDefault();installEvt=e;showInstall()});
window.addEventListener("appinstalled",()=>{installEvt=null;showInstall()});
if($("lpApp"))$("lpApp").onclick=installApp;
if("serviceWorker" in navigator)window.addEventListener("load",()=>navigator.serviceWorker.register("/sw.js").catch(()=>{}));
showInstall();
handleHash();paidReturn();
api("/api/state").then(j=>{setState(j);if(!paidBack)catchUp()}).catch(e=>{S={signedIn:false};render();toast(navigator.onLine?e.message:"You're offline. Check your internet and try again.")});
render();

/* ---------- pop-up notifications (Web Push) ---------- */
const pushOK=()=>"serviceWorker" in navigator&&"PushManager" in window&&"Notification" in window&&!!(S.me&&S.me.pushKey);
async function pushState(){if(!pushOK())return null;try{const r=await navigator.serviceWorker.ready;return await r.pushManager.getSubscription()}catch(e){return null}}
function b64u(t){const b=atob((t+"=".repeat((4-t.length%4)%4)).replace(/-/g,"+").replace(/_/g,"/"));return Uint8Array.from(b,c=>c.charCodeAt(0))}
async function pushOn(){
  if(!pushOK()){toast(isIOS()&&!isStandalone()?"On iPhone, add clipup to your Home Screen first, then turn this on there.":"This browser can't show notifications.");return}
  let perm=Notification.permission;if(perm!=="granted")perm=await Notification.requestPermission();
  if(perm!=="granted"){toast("Notifications are blocked. Allow them for clipup.org in your browser settings.");return}
  try{const r=await navigator.serviceWorker.ready;let sub=await r.pushManager.getSubscription();
    if(!sub)sub=await r.pushManager.subscribe({userVisibleOnly:true,applicationServerKey:b64u(S.me.pushKey)});
    const j=sub.toJSON();await doA("pushOn",{endpoint:j.endpoint,p256dh:j.keys.p256dh,auth:j.keys.auth},"Notifications are on for this device");render()}
  catch(e){toast("Couldn't turn on notifications. Try again.")}}
async function pushQuietOff(){const sub=await pushState();if(!sub)return;try{await api("/api/do/pushOff",{endpoint:sub.endpoint})}catch(e){}try{await sub.unsubscribe()}catch(e){}}
async function pushOff(){await pushQuietOff();toast("Notifications are off for this device");render()}
function paintPush(box){pushState().then(sub=>{box.textContent="";
  if(sub){box.appendChild(el("p","mut","Pop-up notifications are on for this device."));box.appendChild(row(btn("pill g","Turn off on this device",pushOff)))}
  else{box.appendChild(el("p","mut","Get a pop-up on this phone or computer when someone makes you an offer, accepts yours, or sends you a message."));box.appendChild(row(btn("pill","Turn on pop-up notifications",pushOn)))}})}
/** A small card on Offers asking to turn on pop-ups, until the member turns them on or says not now. */
function pushAsk(m){if(!pushOK()||Notification.permission==="denied")return;let no=false;try{no=localStorage.getItem("clipup_pushask")==="no"}catch(e){}if(no)return;
  const c=el("div","card pushask");c.hidden=true;m.appendChild(c);
  pushState().then(sub=>{if(sub)return;c.hidden=false;
    c.appendChild(el("p","","Get a pop-up when someone makes you an offer or messages you."));
    c.appendChild(row(btn("pill","Turn on",pushOn),btn("pill g","Not now",()=>{try{localStorage.setItem("clipup_pushask","no")}catch(e){}c.remove()})))})}
