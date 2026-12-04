// Ban web (iPhone): lam thay phan "AndroidApp" cua ung dung Android
(()=>{
if(window.AndroidApp)return;
const el=(tag,props={},parent)=>{const n=Object.assign(document.createElement(tag),props);if(parent)parent.appendChild(n);return n};
const overlay=()=>el("div",{className:"web-overlay"},document.body);
const closeButton=(box,fn)=>el("button",{textContent:"✖️ Đóng",className:"alt",onclick:fn},box);
const qrImage=text=>{qrcode.stringToBytes=qrcode.stringToBytesFuncs["UTF-8"];const q=qrcode(0,"M");q.addData(text);q.make();return q.createDataURL(6,12)};
const loadImage=src=>new Promise(done=>{if(!src)return done(null);const i=new Image();i.onload=()=>done(i);i.onerror=()=>done(null);i.src=src});
function wrap(c,text,width){const lines=[];String(text).split("\n").forEach(part=>{let line="";part.split(" ").forEach(word=>{const next=line?line+" "+word:word;if(line&&c.measureText(next).width>width){lines.push(line);line=word}else line=next});lines.push(line)});return lines.slice(0,5)}
// Ve phieu A5 len canvas (420x595 diem, phong to 2.5 lan)
async function draw(d){const cv=el("canvas",{width:1050,height:1488}),c=cv.getContext("2d");c.scale(2.5,2.5);c.fillStyle="#fff";c.fillRect(0,0,420,596);c.textBaseline="top";
const text=(value,x,y,width,size,bold,align="left",color="#000")=>{c.font=(bold?"bold ":"")+size+"px -apple-system,Roboto,sans-serif";c.textAlign=align;c.fillStyle=color;const at=align==="center"?x+width/2:align==="right"?x+width:x;wrap(c,value,width).forEach(line=>{c.fillText(line,at,y);y+=size*1.3});return y};
const logo=await loadImage(d.logo);if(logo){const k=Math.min(150/logo.width,56/logo.height);c.drawImage(logo,24,20,logo.width*k,logo.height*k)}
let y=Math.max(text(d.company,180,24,216,9,true,"right","#1e3a8a"),76)+6;c.fillStyle="#1e3a8a";c.fillRect(24,y,372,1.5);
y=text("PHIẾU BẢO HÀNH",24,y+8,372,16,true,"center");y=text("Số: "+d.code,24,y,372,9,false,"center")+6;
d.rows.forEach(([k,v])=>{text(k,24,y,100,9);y=text(v,128,y,268,9)+3});
const qr=await loadImage(qrImage(d.qr)),side=Math.max(70,Math.min(100,431-y));c.imageSmoothingEnabled=false;c.drawImage(qr,210-side/2,y,side,side);
[["KHÁCH HÀNG",d.customer],["NHÂN VIÊN",d.staff]].forEach(([title,name],i)=>{const x=24+i*191;c.strokeStyle="#999";c.strokeRect(x,438,181,126);text(title,x,444,181,9,true,"center");text("(Ký, ghi rõ họ tên)",x,457,181,8,false,"center");text(name,x+4,544,173,10,true,"center")});
text("By Trường Sinh",24,574,372,7,false,"right","#777");return cv}
// File PDF mot trang A5 chua anh JPEG cua phieu
function toPdf(cv){const jpg=atob(cv.toDataURL("image/jpeg",.92).split(",")[1]),stream="q 420 0 0 595 0 0 cm /I Do Q";
const objs=["<</Type/Catalog/Pages 2 0 R>>","<</Type/Pages/Kids[3 0 R]/Count 1>>","<</Type/Page/Parent 2 0 R/MediaBox[0 0 420 595]/Resources<</XObject<</I 4 0 R>>>>/Contents 5 0 R>>",
`<</Type/XObject/Subtype/Image/Width ${cv.width}/Height ${cv.height}/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length ${jpg.length}>>\nstream\n${jpg}\nendstream`,`<</Length ${stream.length}>>\nstream\n${stream}\nendstream`];
let out="%PDF-1.4\n";const at=objs.map((o,i)=>{const p=out.length;out+=`${i+1} 0 obj\n${o}\nendobj\n`;return p}),xref=out.length;
out+=`xref\n0 ${objs.length+1}\n0000000000 65535 f \n`+at.map(p=>String(p).padStart(10,"0")+" 00000 n \n").join("")+`trailer\n<</Size ${objs.length+1}/Root 1 0 R>>\nstartxref\n${xref}\n%%EOF`;
return Uint8Array.from(out,ch=>ch.charCodeAt(0))}
const SAFARI="Hãy mở trang này bằng Safari (bấm nút ⋯ rồi chọn Mở bằng trình duyệt).";
const shareHint=(file,box)=>{if(!(navigator.canShare&&navigator.canShare({files:[file]})))el("p",{textContent:"Trình duyệt này không gửi file thẳng sang Zalo được. "+SAFARI},box)};
if(/Zalo|FBAN|FBAV|Instagram/i.test(navigator.userAgent))el("p",{className:"warn noprint",textContent:"⚠️ Đang mở bên trong ứng dụng khác, một số nút có thể không chạy. "+SAFARI},document.querySelector("header").parentNode).scrollIntoView();
async function sendPdf(json,title){try{const d=JSON.parse(json),file=new File([toPdf(await draw(d))],d.file,{type:"application/pdf"}),box=overlay();
el("h2",{textContent:"Phiếu "+d.code},box);
if(navigator.canShare&&navigator.canShare({files:[file]}))el("button",{textContent:title,onclick:()=>navigator.share({files:[file]}).then(()=>box.remove()).catch(()=>{})},box);
el("a",{textContent:"📄 Mở / tải file PDF",href:URL.createObjectURL(file),download:d.file,target:"_blank"},box);shareHint(file,box);closeButton(box,()=>box.remove())}catch(e){alert("Không tạo được file PDF")}}
function scan(){const box=overlay(),view=el("div",{id:"web-reader"},box),reader=new Html5Qrcode(view.id);let closed=false,running=false;
const close=()=>{if(closed)return;closed=true;(running?reader.stop():Promise.resolve()).catch(()=>{}).finally(()=>box.remove())};closeButton(box,close);
reader.start({facingMode:"environment"},{fps:10},code=>{if(closed)return;close();onScan(code)},()=>{}).then(()=>{running=true;if(closed)reader.stop().finally(()=>box.remove())}).catch(()=>{close();alert("Không mở được camera. Hãy cho phép quyền Camera, hoặc dùng Đọc mã từ ảnh.")})}
function scanPhoto(){const input=el("input",{type:"file",accept:"image/*",hidden:true},document.body),holder=el("div",{id:"web-photo",hidden:true},document.body);
input.onchange=async()=>{try{const code=await new Html5Qrcode(holder.id).scanFile(input.files[0],false);onScan(code)}catch(e){alert("Không đọc được mã. Chụp gần hơn, rõ nét và đủ sáng.")}input.remove();holder.remove()};input.click()}
function shareFile(name,base64){const file=new File([Uint8Array.from(atob(base64),ch=>ch.charCodeAt(0))],name,{type:"application/pdf"}),box=overlay();
el("h2",{textContent:name},box);
if(navigator.canShare&&navigator.canShare({files:[file]}))el("button",{textContent:"💬 Gửi qua Zalo",onclick:()=>navigator.share({files:[file]}).then(()=>box.remove()).catch(()=>{})},box);
el("a",{textContent:"📄 Mở / tải file PDF",href:URL.createObjectURL(file),download:name,target:"_blank"},box);shareHint(file,box);closeButton(box,()=>box.remove())}
window.AndroidApp={shareFile,scan,scanPhoto,qr:text=>{try{return qrImage(text)}catch(e){return""}},pdf:json=>sendPdf(json,"📤 Lưu / chia sẻ PDF"),share:json=>sendPdf(json,"💬 Gửi qua Zalo"),print:()=>window.print(),printA4:()=>window.print(),makePdfBytes:async json=>toPdf(await draw(JSON.parse(json)))};
el("style",{textContent:".web-overlay{position:fixed;inset:0;z-index:99;background:#f2f2f7;padding:calc(env(safe-area-inset-top) + 20px) 16px;overflow:auto;text-align:center}.web-overlay a{display:block;margin-top:14px;font-weight:700}#web-reader{width:100%;max-width:420px;margin:auto}header{padding-top:env(safe-area-inset-top)}@media print{.web-overlay{display:none}}"},document.head);
if("serviceWorker" in navigator)navigator.serviceWorker.register("sw.js").catch(()=>{});
})();
