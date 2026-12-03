// Dong bo qua Firebase (REST). Bao mat do Firestore Rules quyet dinh.
const FB={apiKey:"AIzaSyAfABZi4TwkhZ2lVmo37L2Y0kDLdDuTDmI",projectId:"fir-baohanh-db564"};
const DB=`projects/${FB.projectId}/databases/(default)/documents`;
const API="https://firestore.googleapis.com/v1/";
let auth=load("auth",null),meta=load("syncMeta",{last:"1970-01-01T00:00:00Z",done:{}}),syncing=null,again=false,timer=0,syncNote="";
// Ban cu bo qua ban ghi la: tai lai mot lan sau khi cap nhat
if((meta.ver||0)<17){meta.last="1970-01-01T00:00:00Z";meta.ver=17}
const newId=()=>Date.now().toString(36)+Math.random().toString(36).slice(2,8);
async function post(url,body,token){const r=await fetch(url,{method:"POST",headers:{"Content-Type":"application/json",...(token?{Authorization:"Bearer "+token}:{})},body:JSON.stringify(body)});
const j=await r.json().catch(()=>({}));if(!r.ok){const e=new Error((Array.isArray(j)?j[0]:j)?.error?.message||"HTTP "+r.status);e.status=r.status;throw e}return j}
async function signIn(email,password){const j=await post("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key="+FB.apiKey,{email,password,returnSecureToken:true});
auth={email:j.email,refresh:j.refreshToken,token:j.idToken,until:Date.now()+(+j.expiresIn-60)*1000};save("auth",auth);meta={last:"1970-01-01T00:00:00Z",done:meta.done};save("syncMeta",meta)}
async function idToken(){if(Date.now()<auth.until)return auth.token;
const j=await post("https://securetoken.googleapis.com/v1/token?key="+FB.apiKey,{grant_type:"refresh_token",refresh_token:auth.refresh});
Object.assign(auth,{token:j.id_token,refresh:j.refresh_token,until:Date.now()+(+j.expires_in-60)*1000});save("auth",auth);return auth.token}
// Moi ban ghi: t_<ma phieu>, o_<id don>, p_all (san pham), s_all (cai dat)
function records(){let added=false;orders.forEach(o=>{if(!o.id){o.id=newId();added=true}});if(added)localStorage.setItem("orders",JSON.stringify(orders));
const out={};tickets.forEach(t=>{if(t.code!=="BH-DEMO-001")out["t_"+t.code]=JSON.stringify(t)});orders.forEach(o=>out["o_"+o.id]=JSON.stringify(o));
extras.forEach(e=>out["x_"+e.id]=JSON.stringify(e));suppliers.forEach(s=>out["n_"+s.id]=JSON.stringify(s));receipts.forEach(r=>out["r_"+r.id]=JSON.stringify(r));if(Object.values(receiptInfo).some(Boolean))out.i_all=JSON.stringify(receiptInfo);if(products.length)out.p_all=JSON.stringify(products);out.s_all=JSON.stringify({cats,catMonths,hotline});const company=load("company",""),logo=load("logo2","")||"";if(company||logo)out.b_all=JSON.stringify({company,logo:logo.length<700000?logo:""});return out}
function applyRemote(id,json){const v=JSON.parse(json),mineNow=records()[id],before=meta.done[id];
if(id[0]==="t"){let local=tickets.find(t=>t.code===v.code);
if(local&&before===undefined&&(local.phone!==v.phone||local.product!==v.product)){local.code+="-"+newId().slice(-3).toUpperCase();local=null}
if(local&&before!==undefined&&mineNow!==before)return;
local?Object.assign(local,v):tickets.unshift(v)}
else if(id[0]==="o"){const local=orders.find(o=>o.id===v.id);if(local&&before!==undefined&&mineNow!==before)return;local?Object.assign(local,v):orders.unshift(v)}
else if(before!==undefined&&mineNow!==before)return;
else if(id[0]==="n"){const found=suppliers.find(s=>s.id===v.id);found?Object.assign(found,v):suppliers.push(v)}
else if(id[0]==="r"){const found=receipts.find(r=>r.id===v.id);found?Object.assign(found,v):receipts.push(v)}
else if(id==="i_all")receiptInfo=v;
else if(id[0]==="x"){const i=extras.findIndex(e=>e.id===v.id);i<0?extras.push(v):extras[i]=v}
else if(id==="p_all")products=v;
else if(id==="b_all"){if(v.company)localStorage.setItem("company",JSON.stringify(v.company));if(v.logo){localStorage.setItem("logo2",JSON.stringify(v.logo));show(v.logo)}}
else if(id==="s_all"){v.cats.forEach(c=>{if(!cats.includes(c))cats.push(c)});if(before!==undefined)cats=v.cats;catMonths=v.catMonths||{};hotline=v.hotline||hotline}
meta.done[id]=json}
function persist(){for(const [k,v] of Object.entries({tickets,orders,products,extras,suppliers,receipts,receiptInfo,cats,catMonths,hotline,syncMeta:meta}))localStorage.setItem(k,JSON.stringify(v))}
async function runSync(){const token=await idToken();
const rows=await post(API+DB+":runQuery",{structuredQuery:{from:[{collectionId:"records"}],where:{fieldFilter:{field:{fieldPath:"at"},op:"GREATER_THAN",value:{timestampValue:meta.last}}},orderBy:[{field:{fieldPath:"at"},direction:"ASCENDING"}]}},token);
for(const {document:d} of rows){if(!d)continue;applyRemote(decodeURIComponent(d.name.split("/").pop()),d.fields.data.stringValue);meta.last=d.fields.at.timestampValue}
persist();
const dirty=Object.entries(records()).filter(([id,json])=>meta.done[id]!==json);
for(let i=0;i<dirty.length;i+=100){const part=dirty.slice(i,i+100);
await post(API+DB+":commit",{writes:part.map(([id,json])=>({update:{name:`${DB}/records/${id.replace(/\//g,"-")}`,fields:{data:{stringValue:json}}},updateTransforms:[{fieldPath:"at",setToServerValue:"REQUEST_TIME"}]}))},token);
part.forEach(([id,json])=>meta.done[id]=json);persist()}}
function setNote(text){syncNote=text;const el=$("syncnote");if(el)el.textContent=text}
function syncNow(){if(!auth)return Promise.resolve();if(syncing){again=true;return syncing}
setNote("Đang đồng bộ…");
syncing=runSync().then(()=>setNote("Đã đồng bộ lúc "+new Date().toLocaleTimeString("vi-VN"))).catch(e=>setNote(
e.status===403?"Chưa được cấp quyền: kiểm tra Rules trong Firebase":/TOKEN|USER_/.test(e.message)?"Phiên đăng nhập hết hạn, hãy đăng nhập lại":"Chưa đồng bộ được ("+e.message+"). Sẽ thử lại.")).finally(()=>{syncing=null;if(again){again=false;syncNow()}});return syncing}
function queueSync(){clearTimeout(timer);timer=setTimeout(syncNow,2000)}
function syncCard(){return auth?`<div class="card"><h2>Đồng bộ online</h2><small>${esc(auth.email)}</small><p id="syncnote">${esc(syncNote||"Chờ đồng bộ")}</p><button id="syncbtn">Đồng bộ ngay</button><button class="alt" id="logout">Đăng xuất</button></div>`
:`<div class="card"><h2>Đồng bộ online</h2><input id="em" type="email" placeholder="Email nhân viên"><input id="pw" type="password" placeholder="Mật khẩu"><button id="login">Đăng nhập</button><p id="syncnote">${esc(syncNote)}</p></div>`}
function bindSync(){if($("syncbtn"))$("syncbtn").onclick=syncNow;
if($("logout"))$("logout").onclick=()=>{auth=null;save("auth",null);syncNote="";account()};
if($("login"))$("login").onclick=async()=>{setNote("Đang đăng nhập…");try{await signIn($("em").value.trim(),$("pw").value);account();syncNow()}catch(e){setNote(/CREDENTIALS|PASSWORD|EMAIL/.test(e.message)?"Sai email hoặc mật khẩu":"Không đăng nhập được: "+e.message)}}}
setInterval(()=>{if(!document.hidden)syncNow()},60000);
document.addEventListener("visibilitychange",()=>{if(!document.hidden)syncNow()});
syncNow();
