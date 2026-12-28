// Openagent motion graphics: 3D-tilt CLI cards, scroll reveals, and live terminal typing demo

document.querySelectorAll('.tilt-card').forEach((card) => {
  card.addEventListener('pointermove', (e) => {
    const rect = card.getBoundingClientRect();
    const x = (e.clientX - rect.left) / rect.width - 0.5;
    const y = (e.clientY - rect.top) / rect.height - 0.5;
    card.style.transform = `perspective(800px) rotateX(${(-y * 8).toFixed(2)}deg) rotateY(${(x * 8).toFixed(2)}deg) translateY(-2px)`;
  });
  card.addEventListener('pointerleave', () => {
    card.style.transform = 'perspective(800px) rotateX(0deg) rotateY(0deg) translateY(0)';
  });
});

const revealObserver = new IntersectionObserver(
  (entries) => {
    entries.forEach((entry) => {
      if (entry.isIntersecting) {
        entry.target.classList.add('visible');
        revealObserver.unobserve(entry.target);
      }
    });
  },
  { threshold: 0.12 }
);

document.querySelectorAll('.reveal').forEach((el) => revealObserver.observe(el));

const terminalEl = document.getElementById('live-terminal-lines');
if (terminalEl) {
  const frames = [
    [
      '<span style="color:#38bdf8">$</span> openagent status --unified-clis',
      '<span style="color:#34d399">[✓]</span> Antigravity (:8081) · Google OAuth ready',
      '<span style="color:#34d399">[✓]</span> Codex (:8082) · OpenAI ChatGPT session active',
      '<span style="color:#34d399">[✓]</span> Claude Code (:8083) · Claude Sonnet router active',
      '<span style="color:#34d399">[✓]</span> OpenCode (:8084) · Free built-in models ready',
      '<span style="color:#34d399">[✓]</span> Cursor Agent (:8085) · cursor-agent OAuth / Keystore ready',
      '<span style="color:#34d399">[✓]</span> DeepSeek Harness (:8086) · NVIDIA NIM &amp; Groq pool ready'
    ],
    [
      '<span style="color:#a78bfa">$</span> jarvis run --scope workspace "Refactor Jetpack Compose Screen"',
      '<span style="color:#94a3b8">[Jarvis]</span> Scope: In-App Workspace &amp; Terminal only (Zero Accessibility permission)',
      '<span style="color:#38bdf8">[Router]</span> Selected Cursor Agent + Keystore Encrypted ENV',
      '<span style="color:#34d399">[Done]</span> Build verified with &lt;200 DEX registers.'
    ],
    [
      '<span style="color:#fb7185">$</span> hypron-live voice --lang auto "Open YouTube and search Android coding"',
      '<span style="color:#34d399">[HypronGuardian]</span> Target verified SAFE (non-financial)',
      '<span style="color:#38bdf8">[HypronLive]</span> Launched YouTube · ML Kit OCR located Search bar · Executed tap',
      '<span style="color:#f59e0b">[Guard]</span> Switching to UPI app detected → Hypron Live paused for banking security.'
    ]
  ];

  let idx = 0;
  const renderFrame = () => {
    terminalEl.innerHTML = frames[idx].map((line) => `<div>${line}</div>`).join('');
    idx = (idx + 1) % frames.length;
  };
  renderFrame();
  setInterval(renderFrame, 4200);
}
