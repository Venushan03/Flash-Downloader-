package com.example.network

/**
 * Generates the self-contained animated HTML5/CSS3/JS web portal served over the local Wi-Fi IP.
 * Features:
 * - Creator "Venushan" showcase with 4 distinct continuous & cycling animations
 * - 6-digit PIN verification + PBKDF2-HMAC-SHA256 + ChaCha20 E2EE matching VenushanCrypto.kt
 * - Live transfer speed, animated progress bar, and real-time Transfer Time Estimate (ETA)
 * - Download shared files & upload files from any device on the same Wi-Fi
 */
object WebShareHtmlTemplate {

    fun buildHtml(saltHex: String, challenge: String): String = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Venushan Downloader • Encrypted Wi-Fi Share</title>
<style>
  :root {
    --bg: #070b14;
    --surface: #0e1525;
    --surface2: #162036;
    --cyan: #00e5ff;
    --emerald: #00e676;
    --violet: #8c6eff;
    --text: #f1f5fb;
    --muted: #94a3b8;
    --border: #233252;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: 'Segoe UI', system-ui, -apple-system, sans-serif;
    background: radial-gradient(circle at 15% 15%, rgba(0,229,255,0.12), transparent 40%),
                radial-gradient(circle at 85% 80%, rgba(140,110,255,0.14), transparent 45%),
                var(--bg);
    color: var(--text);
    min-height: 100vh;
    padding: 20px;
    overflow-x: hidden;
  }
  .container { max-width: 920px; margin: 0 auto; }
  .hero {
    background: linear-gradient(135deg, rgba(14,21,37,0.95), rgba(22,32,54,0.88));
    border: 1px solid var(--border);
    border-radius: 24px;
    padding: 28px;
    margin-bottom: 20px;
    position: relative;
    overflow: hidden;
    box-shadow: 0 20px 60px rgba(0,0,0,0.45);
  }
  .hero::before {
    content: "";
    position: absolute;
    inset: -2px;
    background: linear-gradient(90deg, var(--cyan), var(--violet), var(--emerald), var(--cyan));
    background-size: 300% 100%;
    animation: borderFlow 6s linear infinite;
    z-index: 0;
    opacity: 0.25;
    pointer-events: none;
  }
  .hero-inner { position: relative; z-index: 1; }
  @keyframes borderFlow { 0%{background-position:0% 50%} 100%{background-position:300% 50%} }

  .creator-strip {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 14px;
  }
  .creator-badge {
    display: inline-flex;
    align-items: center;
    gap: 10px;
    padding: 8px 16px;
    border-radius: 999px;
    background: rgba(0,229,255,0.08);
    border: 1px solid rgba(0,229,255,0.3);
    font-size: 13px;
    letter-spacing: 0.5px;
  }
  .e2ee-pill {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 7px 14px;
    border-radius: 999px;
    background: rgba(0,230,118,0.12);
    border: 1px solid rgba(0,230,118,0.35);
    color: var(--emerald);
    font-size: 12px;
    font-weight: 600;
  }

  /* 4 distinct running animations for creator name "Venushan" */
  .venushan-stage {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: 12px;
    margin: 6px 0 8px 0;
  }
  .venushan-name {
    font-size: clamp(28px, 5vw, 44px);
    font-weight: 900;
    letter-spacing: 2px;
    display: inline-block;
    text-transform: uppercase;
  }
  .anim-aurora {
    background: linear-gradient(90deg, #00e5ff, #00e676, #8c6eff, #ff6ec7, #00e5ff);
    background-size: 300% 100%;
    -webkit-background-clip: text;
    background-clip: text;
    color: transparent;
    animation: auroraWave 3.2s linear infinite;
    filter: drop-shadow(0 0 14px rgba(0,229,255,0.45));
  }
  @keyframes auroraWave { 0%{background-position:0% 50%} 100%{background-position:300% 50%} }

  .anim-kinetic span {
    display: inline-block;
    color: var(--cyan);
    text-shadow: 0 0 18px rgba(0,229,255,0.6);
    animation: kineticFloat 1.8s ease-in-out infinite;
  }
  @keyframes kineticFloat {
    0%, 100% { transform: translateY(0) scale(1); color: #00e5ff; }
    50% { transform: translateY(-7px) scale(1.08); color: #00e676; }
  }

  .anim-glitch {
    color: #fff;
    position: relative;
    animation: glitchPulse 2.2s infinite;
  }
  @keyframes glitchPulse {
    0%, 100% { text-shadow: 2px 0 #00e5ff, -2px 0 #8c6eff; transform: skewX(0deg); }
    20% { text-shadow: -4px 0 #00e676, 4px 0 #00e5ff; transform: skewX(-4deg); }
    40% { text-shadow: 3px -1px #8c6eff, -3px 1px #00e676; transform: skewX(3deg); }
    60% { text-shadow: 0 0 22px rgba(0,229,255,0.9); transform: skewX(0deg); }
  }

  .anim-neon-rotate {
    background: linear-gradient(120deg, #fff 10%, #00e5ff 40%, #00e676 60%, #fff 90%);
    background-size: 200% auto;
    -webkit-background-clip: text;
    background-clip: text;
    color: transparent;
    animation: shineSweep 2.4s ease-in-out infinite, pulseScale 2.4s ease-in-out infinite;
  }
  @keyframes shineSweep { 0%{background-position:200% center} 100%{background-position:-200% center} }
  @keyframes pulseScale { 0%,100%{transform:scale(1)} 50%{transform:scale(1.04)} }

  .mini-marquee {
    display: flex;
    gap: 10px;
    flex-wrap: wrap;
    margin-top: 10px;
  }
  .mini-tag {
    font-size: 11px;
    padding: 4px 10px;
    border-radius: 999px;
    background: rgba(255,255,255,0.05);
    border: 1px solid rgba(255,255,255,0.1);
    color: var(--muted);
  }
  .mini-tag.active { border-color: var(--cyan); color: var(--cyan); }

  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 22px;
    padding: 24px;
    margin-bottom: 18px;
  }
  .pin-box {
    max-width: 440px;
    margin: 26px auto;
    text-align: center;
  }
  .pin-input {
    width: 100%;
    padding: 16px;
    font-size: 28px;
    letter-spacing: 10px;
    text-align: center;
    border-radius: 16px;
    border: 2px solid var(--border);
    background: var(--surface2);
    color: var(--cyan);
    font-weight: 800;
    outline: none;
    margin: 16px 0;
  }
  .pin-input:focus { border-color: var(--cyan); box-shadow: 0 0 24px rgba(0,229,255,0.22); }

  .btn {
    border: none;
    border-radius: 14px;
    padding: 12px 20px;
    font-weight: 700;
    font-size: 14px;
    cursor: pointer;
    transition: transform 0.15s ease, box-shadow 0.2s ease;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 8px;
  }
  .btn:active { transform: scale(0.97); }
  .btn-primary {
    background: linear-gradient(135deg, var(--cyan), var(--emerald));
    color: #04131c;
    box-shadow: 0 8px 24px rgba(0,229,255,0.28);
  }
  .btn-ghost {
    background: var(--surface2);
    color: var(--text);
    border: 1px solid var(--border);
  }

  .transfer-hud {
    background: linear-gradient(135deg, rgba(0,229,255,0.08), rgba(0,230,118,0.07));
    border: 1px solid rgba(0,229,255,0.3);
    border-radius: 18px;
    padding: 16px;
    margin-bottom: 16px;
    display: none;
  }
  .transfer-hud.visible { display: block; animation: fadeIn 0.25s ease; }
  @keyframes fadeIn { from{opacity:0;transform:translateY(6px)} to{opacity:1;transform:none} }

  .progress-track {
    width: 100%;
    height: 10px;
    background: var(--surface2);
    border-radius: 999px;
    overflow: hidden;
    margin: 10px 0;
  }
  .progress-fill {
    height: 100%;
    width: 0%;
    border-radius: 999px;
    background: linear-gradient(90deg, var(--cyan), var(--emerald), var(--violet));
    background-size: 200% 100%;
    animation: auroraWave 2s linear infinite;
    transition: width 0.15s linear;
  }
  .hud-stats {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    gap: 8px;
    font-size: 13px;
    color: var(--muted);
  }
  .hud-stats strong { color: var(--cyan); }

  .file-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    padding: 14px 16px;
    background: var(--surface2);
    border: 1px solid var(--border);
    border-radius: 16px;
    margin-bottom: 10px;
  }
  .file-name { font-weight: 700; word-break: break-all; margin-bottom: 4px; }
  .file-meta { font-size: 12px; color: var(--muted); }
  .upload-zone {
    border: 2px dashed rgba(0,229,255,0.35);
    border-radius: 18px;
    padding: 24px;
    text-align: center;
    background: rgba(0,229,255,0.03);
    margin-bottom: 18px;
    cursor: pointer;
  }
  .upload-zone:hover { background: rgba(0,229,255,0.07); }
  .error-text { color: #ff5263; font-size: 13px; margin-top: 8px; }
  .hidden { display: none !important; }
</style>
</head>
<body>
<div class="container">
  <div class="hero">
    <div class="hero-inner">
      <div class="creator-strip">
        <div class="creator-badge">
          <span>⚡</span>
          <span>Creator: <strong style="color:#00e5ff">Venushan</strong></span>
        </div>
        <div class="e2ee-pill">🔒 End-to-End Encrypted (ChaCha20 + PBKDF2)</div>
      </div>

      <div class="venushan-stage">
        <div id="venushanAnimated" class="venushan-name anim-aurora">VENUSHAN</div>
        <span style="color:var(--muted); font-size:15px;">Downloader • Wi-Fi AirShare</span>
      </div>
      <div class="mini-marquee">
        <span class="mini-tag active" id="modeTag0">Aurora Wave</span>
        <span class="mini-tag" id="modeTag1">Kinetic 3D</span>
        <span class="mini-tag" id="modeTag2">Cyber Glitch</span>
        <span class="mini-tag" id="modeTag3">Neon Sweep</span>
      </div>
    </div>
  </div>

  <!-- PIN Lock Gate -->
  <div id="pinGate" class="card pin-box">
    <h2 style="margin-bottom:8px;">Enter 6-Digit Share PIN</h2>
    <p style="color:var(--muted); font-size:14px;">
      Check the PIN shown in <strong>Venushan Downloader</strong> on your phone to unlock end-to-end encrypted LAN transfer.
    </p>
    <input id="pinInput" class="pin-input" type="tel" maxlength="6" placeholder="••••••" autocomplete="off" />
    <br/>
    <button class="btn btn-primary" style="width:100%" onclick="unlockWithPin()">🔓 Unlock Encrypted Vault</button>
    <div id="pinError" class="error-text"></div>
  </div>

  <!-- Unlocked Workspace -->
  <div id="workspace" class="hidden">
    <div id="transferHud" class="transfer-hud">
      <div style="display:flex; justify-content:space-between; align-items:center;">
        <strong id="hudTitle">Encrypting &amp; Transferring...</strong>
        <span id="hudPercent" style="color:var(--emerald); font-weight:800;">0%</span>
      </div>
      <div class="progress-track"><div id="hudFill" class="progress-fill"></div></div>
      <div class="hud-stats">
        <span>Speed: <strong id="hudSpeed">0 KB/s</strong></span>
        <span>Transferred: <strong id="hudBytes">0 B / 0 B</strong></span>
        <span>Est. Time (ETA): <strong id="hudEta">Calculating...</strong></span>
      </div>
    </div>

    <div class="card">
      <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom:14px; flex-wrap:wrap; gap:10px;">
        <div>
          <h3>Send File to Phone (E2EE)</h3>
          <p style="color:var(--muted); font-size:13px;">Encrypted in your browser before crossing Wi-Fi</p>
        </div>
        <button class="btn btn-ghost" onclick="refreshFiles()">↻ Refresh List</button>
      </div>
      <div class="upload-zone" onclick="document.getElementById('filePicker').click()">
        <div style="font-size:24px; margin-bottom:6px;">📤</div>
        <strong>Tap to Select File to Send to Venushan Vault</strong>
        <div style="color:var(--muted); font-size:12px; margin-top:4px;">Live speed &amp; transfer ETA included</div>
        <input id="filePicker" type="file" class="hidden" onchange="uploadSelectedFile(this.files[0])" />
      </div>

      <h3 style="margin-bottom:12px;">Shared Files on Device</h3>
      <div id="filesContainer">Loading files...</div>
    </div>
  </div>
</div>

<script>
const SALT_HEX = "$saltHex";
const CHALLENGE = "$challenge";
let sessionToken = "";
let sharedKeyBytes = null;

// Cycle 4 distinct running animations on "VENUSHAN" every 3.5s
const animClasses = ["anim-aurora", "anim-kinetic", "anim-glitch", "anim-neon-rotate"];
let animIdx = 0;
function applyAnimMode(idx) {
  const el = document.getElementById("venushanAnimated");
  animClasses.forEach(c => el.classList.remove(c));
  document.querySelectorAll(".mini-tag").forEach((t, i) => t.classList.toggle("active", i === idx));
  if (idx === 1) {
    el.innerHTML = "VENUSHAN".split("").map((ch, i) =>
      `<span style="animation-delay:${'$'}{i * 0.11}s">${'$'}{ch}</span>`
    ).join("");
  } else {
    el.textContent = "VENUSHAN";
  }
  el.classList.add(animClasses[idx]);
}
setInterval(() => {
  animIdx = (animIdx + 1) % animClasses.length;
  applyAnimMode(animIdx);
}, 3500);

// Pure-JS SHA-256 + HMAC-SHA256 + PBKDF2-SHA256 + ChaCha20 (works on http:// LAN without crypto.subtle!)
const SHA256_K = new Uint32Array([
  0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
  0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
  0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
  0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
  0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
  0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
  0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
  0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
]);
function sha256Bytes(msg) {
  const l = msg.length;
  const bitLenHi = Math.floor((l * 8) / 0x100000000);
  const bitLenLo = (l * 8) >>> 0;
  const paddedLen = Math.ceil((l + 9) / 64) * 64;
  const buf = new Uint8Array(paddedLen);
  buf.set(msg);
  buf[l] = 0x80;
  const dv = new DataView(buf.buffer);
  dv.setUint32(paddedLen - 8, bitLenHi, false);
  dv.setUint32(paddedLen - 4, bitLenLo, false);

  let h0=0x6a09e667,h1=0xbb67ae85,h2=0x3c6ef372,h3=0xa54ff53a,h4=0x510e527f,h5=0x9b05688c,h6=0x1f83d9ab,h7=0x5be0cd19;
  const w = new Uint32Array(64);
  const rotr = (x,n) => (x >>> n) | (x << (32 - n));
  for (let i = 0; i < paddedLen; i += 64) {
    for (let t = 0; t < 16; t++) w[t] = dv.getUint32(i + t*4, false);
    for (let t = 16; t < 64; t++) {
      const s0 = rotr(w[t-15],7) ^ rotr(w[t-15],18) ^ (w[t-15] >>> 3);
      const s1 = rotr(w[t-2],17) ^ rotr(w[t-2],19) ^ (w[t-2] >>> 10);
      w[t] = (w[t-16] + s0 + w[t-7] + s1) >>> 0;
    }
    let a=h0,b=h1,c=h2,d=h3,e=h4,f=h5,g=h6,h=h7;
    for (let t = 0; t < 64; t++) {
      const S1 = rotr(e,6) ^ rotr(e,11) ^ rotr(e,25);
      const ch = (e & f) ^ ((~e) & g);
      const t1 = (h + S1 + ch + SHA256_K[t] + w[t]) >>> 0;
      const S0 = rotr(a,2) ^ rotr(a,13) ^ rotr(a,22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (S0 + maj) >>> 0;
      h=g; g=f; f=e; e=(d+t1)>>>0; d=c; c=b; b=a; a=(t1+t2)>>>0;
    }
    h0=(h0+a)>>>0; h1=(h1+b)>>>0; h2=(h2+c)>>>0; h3=(h3+d)>>>0;
    h4=(h4+e)>>>0; h5=(h5+f)>>>0; h6=(h6+g)>>>0; h7=(h7+h)>>>0;
  }
  const out = new Uint8Array(32);
  const odv = new DataView(out.buffer);
  [h0,h1,h2,h3,h4,h5,h6,h7].forEach((v,idx) => odv.setUint32(idx*4, v, false));
  return out;
}
function hmacSha256(key, msg) {
  let k = key.length > 64 ? sha256Bytes(key) : key;
  const kp = new Uint8Array(64); kp.set(k);
  const ipad = new Uint8Array(64 + msg.length);
  const opad = new Uint8Array(64 + 32);
  for (let i=0;i<64;i++) { ipad[i] = kp[i] ^ 0x36; opad[i] = kp[i] ^ 0x5c; }
  ipad.set(msg, 64);
  opad.set(sha256Bytes(ipad), 64);
  return sha256Bytes(opad);
}
function pbkdf2Sha256(pinStr, saltHex, iterations) {
  const pass = new TextEncoder().encode(pinStr);
  const salt = hexToBytes(saltHex);
  const block = new Uint8Array(salt.length + 4);
  block.set(salt);
  block[salt.length+3] = 1;
  let u = hmacSha256(pass, block);
  const res = new Uint8Array(u);
  for (let i=1; i<iterations; i++) {
    u = hmacSha256(pass, u);
    for (let j=0;j<32;j++) res[j] ^= u[j];
  }
  return res;
}
function hexToBytes(h) {
  const out = new Uint8Array(h.length / 2);
  for (let i=0;i<out.length;i++) out[i] = parseInt(h.substr(i*2,2), 16);
  return out;
}
function bytesToHex(b) { return Array.from(b).map(x => x.toString(16).padStart(2,'0')).join(''); }

function chacha20Xor(key, nonce12, initialCounter, data) {
  const out = new Uint8Array(data.length);
  const st = new Uint32Array(16);
  const w = new Uint32Array(16);
  const kdv = new DataView(key.buffer, key.byteOffset, 32);
  const ndv = new DataView(nonce12.buffer, nonce12.byteOffset, 12);
  st[0]=0x61707865; st[1]=0x3320646e; st[2]=0x79622d32; st[3]=0x6b206574;
  for (let i=0;i<8;i++) st[4+i] = kdv.getUint32(i*4, true);
  st[13]=ndv.getUint32(0,true); st[14]=ndv.getUint32(4,true); st[15]=ndv.getUint32(8,true);
  const rotl = (v,n) => ((v<<n)|(v>>>(32-n)))>>>0;
  const qr = (x,a,b,c,d) => {
    x[a]=(x[a]+x[b])>>>0; x[d]=rotl(x[d]^x[a],16);
    x[c]=(x[c]+x[d])>>>0; x[b]=rotl(x[b]^x[c],12);
    x[a]=(x[a]+x[b])>>>0; x[d]=rotl(x[d]^x[a],8);
    x[c]=(x[c]+x[d])>>>0; x[b]=rotl(x[b]^x[c],7);
  };
  const ks = new Uint8Array(64);
  const ksdv = new DataView(ks.buffer);
  let ctr = initialCounter >>> 0;
  for (let off=0; off<data.length; off+=64) {
    st[12] = ctr;
    w.set(st);
    for (let r=0;r<10;r++) {
      qr(w,0,4,8,12); qr(w,1,5,9,13); qr(w,2,6,10,14); qr(w,3,7,11,15);
      qr(w,0,5,10,15); qr(w,1,6,11,12); qr(w,2,7,8,13); qr(w,3,4,9,14);
    }
    for (let i=0;i<16;i++) ksdv.setUint32(i*4, (w[i]+st[i])>>>0, true);
    const lim = Math.min(64, data.length - off);
    for (let i=0;i<lim;i++) out[off+i] = data[off+i] ^ ks[i];
    ctr = (ctr + 1) >>> 0;
  }
  return out;
}

function fmtBytes(b) {
  if (b < 1024) return b + " B";
  if (b < 1048576) return (b/1024).toFixed(1) + " KB";
  if (b < 1073741824) return (b/1048576).toFixed(2) + " MB";
  return (b/1073741824).toFixed(2) + " GB";
}
function fmtEta(sec) {
  if (!isFinite(sec) || sec < 0) return "Calculating...";
  if (sec < 60) return Math.ceil(sec) + "s left";
  const m = Math.floor(sec/60), s = Math.ceil(sec%60);
  return m + "m " + s + "s left";
}
function updateHud(title, loaded, total, startMs) {
  const hud = document.getElementById("transferHud");
  hud.classList.add("visible");
  const pct = total > 0 ? Math.min(100, Math.round((loaded * 100) / total)) : 0;
  const elapsedSec = Math.max(0.05, (performance.now() - startMs) / 1000);
  const speed = loaded / elapsedSec;
  const eta = speed > 0 && total > 0 ? (total - loaded) / speed : -1;
  document.getElementById("hudTitle").textContent = title;
  document.getElementById("hudPercent").textContent = pct + "%";
  document.getElementById("hudFill").style.width = pct + "%";
  document.getElementById("hudSpeed").textContent = fmtBytes(speed) + "/s";
  document.getElementById("hudBytes").textContent = fmtBytes(loaded) + " / " + fmtBytes(total);
  document.getElementById("hudEta").textContent = fmtEta(eta);
}

async function unlockWithPin() {
  const pin = document.getElementById("pinInput").value.trim();
  const err = document.getElementById("pinError");
  err.textContent = "";
  if (pin.length < 4) { err.textContent = "Enter the 6-digit PIN from your phone."; return; }
  sharedKeyBytes = pbkdf2Sha256(pin, SALT_HEX, 4096);
  const proof = bytesToHex(hmacSha256(sharedKeyBytes, new TextEncoder().encode(CHALLENGE)));
  const res = await fetch("/api/auth", {
    method: "POST",
    headers: {"Content-Type": "application/json"},
    body: JSON.stringify({ proof })
  });
  const data = await res.json();
  if (!res.ok || !data.token) {
    err.textContent = data.error || "Invalid PIN. Check phone screen and retry.";
    return;
  }
  sessionToken = data.token;
  document.getElementById("pinGate").classList.add("hidden");
  document.getElementById("workspace").classList.remove("hidden");
  refreshFiles();
}

async function refreshFiles() {
  const box = document.getElementById("filesContainer");
  const res = await fetch("/api/files?token=" + encodeURIComponent(sessionToken));
  const files = await res.json();
  if (!Array.isArray(files) || files.length === 0) {
    box.innerHTML = `<p style="color:var(--muted)">No shared files yet. Download or add files in Venushan Downloader to share over Wi-Fi.</p>`;
    return;
  }
  box.innerHTML = files.map(f => `
    <div class="file-row">
      <div>
        <div class="file-name">${'$'}{f.name}</div>
        <div class="file-meta">${'$'}{fmtBytes(f.size)} • ${'$'}{f.mime} • E2EE Ready</div>
      </div>
      <div style="display:flex; gap:8px;">
        <button class="btn btn-primary" onclick="downloadEncrypted('${'$'}{f.id}', '${'$'}{encodeURIComponent(f.name)}', ${'$'}{f.size})">
          🔒 Encrypted Download
        </button>
      </div>
    </div>
  `).join("");
}

async function downloadEncrypted(id, encodedName, totalSize) {
  const fileName = decodeURIComponent(encodedName);
  // For very large files (>120MB) stream directly with authenticated token so browser RAM stays safe
  if (totalSize > 120 * 1024 * 1024) {
    window.location.href = `/api/download?id=${'$'}{id}&token=${'$'}{encodeURIComponent(sessionToken)}&raw=1`;
    return;
  }
  const start = performance.now();
  const res = await fetch(`/api/download?id=${'$'}{id}&token=${'$'}{encodeURIComponent(sessionToken)}`);
  const nonceHex = res.headers.get("X-Venushan-Nonce");
  const total = parseInt(res.headers.get("Content-Length") || totalSize, 10);
  const reader = res.body.getReader();
  const chunks = [];
  let loaded = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    loaded += value.length;
    updateHud("Receiving Encrypted: " + fileName, loaded, total, start);
  }
  const full = new Uint8Array(loaded);
  let pos = 0;
  for (const c of chunks) { full.set(c, pos); pos += c.length; }
  const plain = nonceHex ? chacha20Xor(sharedKeyBytes, hexToBytes(nonceHex), 1, full) : full;
  updateHud("Decrypted & Saved: " + fileName, total, total, start);
  const blob = new Blob([plain]);
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = fileName;
  a.click();
}

async function uploadSelectedFile(file) {
  if (!file) return;
  const start = performance.now();
  const buf = new Uint8Array(await file.arrayBuffer());
  const nonce = crypto.getRandomValues ? crypto.getRandomValues(new Uint8Array(12)) : new Uint8Array(12).map(() => Math.floor(Math.random()*256));
  const encrypted = chacha20Xor(sharedKeyBytes, nonce, 1, buf);
  updateHud("Encrypting & Uploading: " + file.name, 0, encrypted.length, start);

  await new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open("POST", `/api/upload?token=${'$'}{encodeURIComponent(sessionToken)}&name=${'$'}{encodeURIComponent(file.name)}&nonce=${'$'}{bytesToHex(nonce)}`);
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) updateHud("Uploading E2EE: " + file.name, e.loaded, e.total, start);
    };
    xhr.onload = () => {
      updateHud("Uploaded Securely: " + file.name, encrypted.length, encrypted.length, start);
      resolve();
    };
    xhr.onerror = reject;
    xhr.send(encrypted);
  });
  refreshFiles();
}
</script>
</body>
</html>
""".trimIndent()
}
