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
    assert not err, err
    print("web ok"); b.close()
