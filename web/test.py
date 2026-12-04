from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.webkit.launch(); c = b.new_context(**p.devices["iPhone 13"]); g = c.new_page(); err = []
    g.on("pageerror", lambda e: err.append(str(e))); g.on("dialog", lambda d: d.accept())
    g.goto("http://localhost:8000/"); g.wait_for_timeout(1500)
    g.click("[data-a=new]"); g.fill("#cu", "Khach"); g.fill("#ph", "0911111111"); g.fill("#pr", "Quat"); g.fill("#nv", "NV"); g.click("#ok")
    assert g.evaluate("document.querySelector('.qr img').src.startsWith('data:image')"), "qr"
    head = g.evaluate("async()=>{const b=await AndroidApp.makePdfBytes(pdfData(tickets[0]));return [String.fromCharCode(...b.slice(0,8)),b.length]}")
    assert head[0].startswith("%PDF-1.4") and head[1] > 20000, head
    g.click("#zalo"); g.wait_for_selector(".web-overlay a")
    g.click(".web-overlay button.alt")
    got = g.evaluate("""async()=>{const blob=await (await fetch(document.querySelector('.qr img').src)).blob();
      const d=document.createElement('div');d.id='t';d.hidden=true;document.body.appendChild(d);
      return new Html5Qrcode('t').scanFile(new File([blob],'q.gif',{type:blob.type}),false)}""")
    assert got.startswith("S-BAOHANH") and "Mã phiếu: BH-" in got, got
    # Tao phieu roi bam tung nut bang cham tay, nhu tren iPhone (co va khong co chia se file)
    for share in (False, True):
        c2 = b.new_context(**p.devices["iPhone 13"]); h = c2.new_page(); h.on("pageerror", lambda e: err.append(str(e))); said = []
        h.on("dialog", lambda d: (said.append(d.message), d.accept()))
        if share: h.add_init_script("navigator.canShare=()=>true;navigator.share=()=>{window.shared=1;return Promise.resolve()}")
        h.goto("http://localhost:8000/"); h.wait_for_timeout(1500)
        for button in ("ok", "okz"):
            h.tap('[data-t="0"]'); h.tap("[data-a=new]"); h.fill("#cu", "Khach"); h.fill("#ph", "0911111111"); h.fill("#pr", "Quat dung"); h.fill("#nv", "NV")
            before = h.evaluate("tickets.length")
            h.locator("#" + button).scroll_into_view_if_needed()
            hit = h.evaluate("i=>{const r=$(i).getBoundingClientRect(),e=document.elementFromPoint(r.x+r.width/2,r.y+r.height/2);return e&&(e.id||e.tagName)}", button)
            h.tap("#" + button); h.wait_for_timeout(2000)
            print("share", share, button, "hit", hit, "saved", h.evaluate("tickets.length") - before, "overlay", h.locator(".web-overlay").count(), "said", said, "err", err)
        if share:
            h.tap(".web-overlay button:not(.alt)"); assert h.evaluate("window.shared") == 1
        c2.close()
    assert not err, err
    print("web ok"); b.close()
