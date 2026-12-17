BEGIN {
    inject = "<meta name=\"color-scheme\" content=\"dark\">" \
        "<meta name=\"theme-color\" content=\"" bg "\">" \
        "<meta name=\"apple-mobile-web-app-capable\" content=\"yes\">" \
        "<meta name=\"apple-mobile-web-app-title\" content=\"Thyme\">" \
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\">" \
        "<style>html,body{background:" bg "!important;margin:0;padding:0;width:100%;height:100%;height:100dvh;overflow:hidden;overscroll-behavior:none;-webkit-tap-highlight-color:transparent;-webkit-text-size-adjust:100%;}" \
        "body{box-sizing:border-box;padding:env(safe-area-inset-top,0px) env(safe-area-inset-right,0px) 0 env(safe-area-inset-left,0px);}" \
        "#terminal-container{background:" bg "!important;margin:0;padding:0;width:100%;height:100%;overflow:hidden;}" \
        "#terminal-container .terminal{padding:2px 4px!important;height:calc(100% - 4px)!important;}" \
        ".xterm-viewport{overflow-y:hidden!important;}" \
        ".xterm-helper-textarea{font-size:16px!important;}" \
        ".thyme-status-bar{display:none;}" \
        "html.thyme-standalone body{padding-top:env(safe-area-inset-top,0px);}" \
        "html.thyme-standalone .thyme-status-bar{display:block;position:fixed;top:0;left:0;right:0;width:100%;height:max(env(safe-area-inset-top,0px),6px);background:" bg ";z-index:9998;pointer-events:none;}" \
        "@media (display-mode:standalone),(display-mode:fullscreen){body{padding-top:env(safe-area-inset-top,0px);}.thyme-status-bar{display:block;position:fixed;top:0;left:0;right:0;width:100%;height:max(env(safe-area-inset-top,0px),6px);background:" bg ";z-index:9998;pointer-events:none;}}" \
        ".thyme-touch-bar{position:fixed;right:max(12px,env(safe-area-inset-right));bottom:max(12px,env(safe-area-inset-bottom));z-index:9999;display:flex;flex-wrap:wrap;align-items:center;gap:5px;max-width:calc(100vw - 24px);padding:5px 7px;border-radius:10px;background:rgba(28,28,32,0.92);border:1px solid #3a3a42;backdrop-filter:blur(8px);-webkit-backdrop-filter:blur(8px);font-family:-apple-system,system-ui,sans-serif;}" \
        ".thyme-touch-extra{display:inline-flex;flex-wrap:wrap;align-items:center;gap:5px;}" \
        ".thyme-touch-bar.collapsed .thyme-touch-extra{display:none;}" \
        ".thyme-touch-btn{appearance:none;border:1px solid #3a3a42;background:#232329;color:#d6d3cd;font-size:13px;font-weight:500;padding:6px 10px;border-radius:7px;touch-action:manipulation;-webkit-tap-highlight-color:transparent;user-select:none;-webkit-user-select:none;cursor:pointer;}" \
        ".thyme-touch-btn:active{background:#3a3a44;transform:scale(0.96);}" \
        ".thyme-touch-btn.active{background:#d4a359;color:#141416;border-color:#d4a359;}" \
        ".thyme-touch-sep{width:1px;height:20px;background:#3a3a42;margin:0 2px;}" \
        ".thyme-font-bar{position:fixed;right:12px;bottom:12px;z-index:9999;display:flex;gap:4px;padding:4px 6px;border-radius:8px;background:rgba(28,28,32,0.92);border:1px solid #3a3a42;opacity:0.45;transition:opacity .15s;font-family:-apple-system,system-ui,sans-serif;}" \
        "@media (hover:hover) and (pointer:fine){.thyme-font-bar:hover{opacity:1;}}" \
        ".thyme-reconnect-btn{position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);z-index:10000;display:none;padding:12px 22px;border-radius:10px;background:#d4a359;color:#141416;border:0;font-size:15px;font-weight:600;cursor:pointer;touch-action:manipulation;box-shadow:0 8px 24px rgba(0,0,0,0.45);font-family:-apple-system,system-ui,sans-serif;}</style>" \
        "<script>(function(){" \
        "function passAltDigit(e){if(e.altKey&&!e.ctrlKey&&!e.metaKey&&(/^[0-9]$/.test(e.key)||/^Digit[0-9]$/.test(e.code))){e.stopImmediatePropagation();}}" \
        "window.addEventListener(\"keydown\",passAltDigit,true);window.addEventListener(\"keypress\",passAltDigit,true);" \
        "if(window.navigator&&window.navigator.standalone){document.documentElement.classList.add(\"thyme-standalone\");}" \
        "var isTouch=navigator.maxTouchPoints>0&&window.matchMedia&&window.matchMedia(\"(pointer: coarse)\").matches;" \
        "if(isTouch&&location.search.indexOf(\"arg=--touch\")===-1){" \
        "history.replaceState(null,\"\",location.pathname+location.search+(location.search?\"&\":\"?\")+\"arg=--touch\"+location.hash);" \
        "}" \
        "var activeWs=null,reconnectBtn=null,wsClosed=false,NativeWS=window.WebSocket;" \
        "function hideTtydReconnectOverlay(){var divs=document.querySelectorAll(\"div\");for(var i=0;i<divs.length;i++){var d=divs[i];if(d!==reconnectBtn&&d.childElementCount===0&&d.textContent&&d.textContent.indexOf(\"Reconnect\")!==-1){d.style.display=\"none\";}}}" \
        "function showReconnect(){wsClosed=true;hideTtydReconnectOverlay();if(reconnectBtn){reconnectBtn.style.display=\"block\";}}" \
        "function hideReconnect(){wsClosed=false;if(reconnectBtn){reconnectBtn.style.display=\"none\";}}" \
        "if(NativeWS){window.WebSocket=function(url,protocols){var ws=protocols!==undefined?new NativeWS(url,protocols):new NativeWS(url);activeWs=ws;ws.addEventListener(\"open\",hideReconnect);ws.addEventListener(\"close\",showReconnect);if(isTouch){ws.addEventListener(\"message\",function(ev){function checkText(txt){if(txt&&txt.indexOf(\"]99;filter\")!==-1){setTimeout(function(){var q=window.prompt(\"Filter events (empty to clear):\");if(q===null||q===\"\"){sendKey(\"\\u001b\");}else{sendKey(q+\"\\r\");}},0);}}if(typeof ev.data===\"string\"){checkText(ev.data);}else if(ev.data instanceof ArrayBuffer){checkText(new TextDecoder().decode(ev.data));}else if(ev.data&&ev.data.arrayBuffer){ev.data.arrayBuffer().then(function(buf){checkText(new TextDecoder().decode(buf));});}});}return ws;};window.WebSocket.prototype=NativeWS.prototype;window.WebSocket.CONNECTING=NativeWS.CONNECTING;window.WebSocket.OPEN=NativeWS.OPEN;window.WebSocket.CLOSING=NativeWS.CLOSING;window.WebSocket.CLOSED=NativeWS.CLOSED;}" \
        "function sendKey(seq){if(activeWs&&activeWs.readyState===1){activeWs.send(new TextEncoder().encode(\"0\"+seq));}}" \
        "function getFontSize(){return(window.term&&window.term.options&&window.term.options.fontSize)||16;}" \
        "function applyFontSize(px){var s=Math.max(10,Math.min(28,px));try{localStorage.setItem(\"thyme_font_size\",String(s));}catch(_e){}if(window.term&&window.term.options){window.term.options.fontSize=s;window.dispatchEvent(new Event(\"resize\"));}}" \
        "function refitTerminal(){window.scrollTo(0,0);if(window.term&&window.term.options){window.term.options.scrollback=0;}if(window.term&&window.term.fit){window.term.fit();}}" \
        "function scheduleRefit(){requestAnimationFrame(refitTerminal);setTimeout(refitTerminal,200);}" \
        "window.addEventListener(\"load\",scheduleRefit);" \
        "window.addEventListener(\"pageshow\",scheduleRefit);" \
        "window.addEventListener(\"orientationchange\",scheduleRefit);" \
        "if(window.visualViewport){window.visualViewport.addEventListener(\"resize\",function(){requestAnimationFrame(refitTerminal);});}" \
        "function lockKeyboard(){var tas=document.querySelectorAll(\".xterm-helper-textarea\");for(var i=0;i<tas.length;i++){tas[i].setAttribute(\"inputmode\",\"none\");tas[i].setAttribute(\"readonly\",\"readonly\");}}" \
        "if(window.MutationObserver){new MutationObserver(function(){if(isTouch){lockKeyboard();}if(wsClosed){hideTtydReconnectOverlay();}}).observe(document.documentElement,{childList:true,subtree:true});}" \
        "document.addEventListener(\"DOMContentLoaded\",function(){" \
        "var statusBar=document.createElement(\"div\");statusBar.className=\"thyme-status-bar\";statusBar.setAttribute(\"aria-hidden\",\"true\");document.body.insertBefore(statusBar,document.body.firstChild);" \
        "reconnectBtn=document.createElement(\"button\");reconnectBtn.type=\"button\";reconnectBtn.className=\"thyme-reconnect-btn\";reconnectBtn.textContent=\"Reconnect ⏎\";reconnectBtn.addEventListener(\"click\",function(e){e.stopPropagation();if(window.fetch){fetch(location.href,{cache:\"reload\"}).then(function(){location.reload();},function(){location.reload();});}else{location.reload();}});document.body.appendChild(reconnectBtn);if(wsClosed){reconnectBtn.style.display=\"block\";}" \
        "var savedFont=null;try{savedFont=parseInt(localStorage.getItem(\"thyme_font_size\")||\"\",10);}catch(_e){}" \
        "if(savedFont>=10&&savedFont<=28){var tries=0;var t=setInterval(function(){if(window.term&&window.term.options){applyFontSize(savedFont);clearInterval(t);}else if(++tries>40){clearInterval(t);}},150);}" \
        "function mkFontBtn(label,delta){var b=document.createElement(\"button\");b.type=\"button\";b.className=\"thyme-touch-btn\";b.textContent=label;b.addEventListener(\"click\",function(e){e.stopPropagation();applyFontSize(getFontSize()+delta);});return b;}" \
        "if(isTouch){" \
        "lockKeyboard();" \
        "var bar=document.createElement(\"div\");bar.className=\"thyme-touch-bar\";" \
        "var collapsed=false;try{collapsed=localStorage.getItem(\"thyme_bar_collapsed\")===\"1\";}catch(_e){}" \
        "if(collapsed){bar.classList.add(\"collapsed\");}" \
        "function mkBtn(label,seq,cls){var b=document.createElement(\"button\");b.type=\"button\";b.className=\"thyme-touch-btn\"+(cls?\" \"+cls:\"\");b.textContent=label;b.addEventListener(\"click\",function(e){e.stopPropagation();if(seq!==null){sendKey(seq);}});return b;}" \
        "var home=mkBtn(\"Home\",\"1\",\"active\");" \
        "var cont=mkBtn(\"Containers\",\"2\",\"\");" \
        "home.addEventListener(\"click\",function(){home.classList.add(\"active\");cont.classList.remove(\"active\");});" \
        "cont.addEventListener(\"click\",function(){cont.classList.add(\"active\");home.classList.remove(\"active\");});" \
        "var extra=document.createElement(\"span\");extra.className=\"thyme-touch-extra\";" \
        "var sep=document.createElement(\"span\");sep.className=\"thyme-touch-sep\";" \
        "var sep2=document.createElement(\"span\");sep2.className=\"thyme-touch-sep\";" \
        "extra.appendChild(sep);" \
        "extra.appendChild(mkBtn(\"Theme\",\"t\"));" \
        "extra.appendChild(mkBtn(\"Events\",\"x\"));" \
        "extra.appendChild(mkBtn(\"Help\",\"?\"));" \
        "extra.appendChild(sep2);" \
        "extra.appendChild(mkFontBtn(\"A-\",-1));" \
        "extra.appendChild(mkFontBtn(\"A+\",1));" \
        "var tog=mkBtn(collapsed?\"▸\":\"▾\",null);" \
        "tog.addEventListener(\"click\",function(){var c=bar.classList.toggle(\"collapsed\");tog.textContent=c?\"▸\":\"▾\";try{localStorage.setItem(\"thyme_bar_collapsed\",c?\"1\":\"0\");}catch(_e){}});" \
        "function stopFocusSteal(e){e.stopPropagation();}" \
        "bar.addEventListener(\"mousedown\",stopFocusSteal);" \
        "bar.addEventListener(\"pointerdown\",stopFocusSteal);" \
        "bar.appendChild(home);bar.appendChild(cont);bar.appendChild(extra);bar.appendChild(tog);document.body.appendChild(bar);" \
        "var sx=0,sy=0,swiping=false;" \
        "document.addEventListener(\"touchstart\",function(e){if(e.touches.length!==1||bar.contains(e.target)){swiping=false;return;}sx=e.touches[0].clientX;sy=e.touches[0].clientY;swiping=true;},{passive:true});" \
        "document.addEventListener(\"touchend\",function(e){if(!swiping||e.changedTouches.length!==1){return;}swiping=false;var dx=e.changedTouches[0].clientX-sx,dy=e.changedTouches[0].clientY-sy;if(Math.abs(dx)>=60&&Math.abs(dx)>Math.abs(dy)*1.5){sendKey(dx<0?\"\\u001b[C\":\"\\u001b[D\");}},{passive:true});" \
        "}else{" \
        "var fbar=document.createElement(\"div\");fbar.className=\"thyme-font-bar\";" \
        "fbar.addEventListener(\"mousedown\",function(e){e.stopPropagation();});" \
        "fbar.addEventListener(\"pointerdown\",function(e){e.stopPropagation();});" \
        "fbar.appendChild(mkFontBtn(\"A-\",-1));" \
        "fbar.appendChild(mkFontBtn(\"A+\",1));" \
        "document.body.appendChild(fbar);" \
        "}" \
        "scheduleRefit();" \
        "});" \
        "})();</script></head>"
    done = 0
}
{
    if (!done) {
        gsub(/<meta[^>]*name=["\047]viewport["\047][^>]*>/, "")
        idx = index($0, "</head>")
        if (idx > 0) {
            printf "%s%s%s\n", substr($0, 1, idx - 1), inject, substr($0, idx + 7)
            done = 1
            next
        }
    }
    print
}
END {
    if (!done) exit 1
}
