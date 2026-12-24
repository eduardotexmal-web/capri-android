(() => {
  const box = document.createElement('pre');
  box.id = 'capri-diagnostics';
  box.textContent = 'CAPRI DIAGNOSTICS ACTIVE\nEsperando errores...';
  box.style.cssText = 'position:fixed;top:60px;left:10px;right:10px;max-height:45%;overflow:auto;background:#111;color:#00ff88;padding:12px;z-index:999999;font:12px monospace;white-space:pre-wrap;';
  document.body.appendChild(box);

  function report(type, message) {
    box.textContent += '\n\n[' + type + '] ' + message;
  }

  window.capriReport = report;
  window.addEventListener('error', event => {
    report('ERROR', (event.message || 'Error desconocido') + ' | ' + (event.filename || '') + ':' + (event.lineno || ''));
  });

  window.addEventListener('unhandledrejection', event => {
    report('PROMISE', event.reason?.stack || String(event.reason));
  });

  report('STATUS', 'Listeners instalados.');
})();
