document.body.insertAdjacentHTML('afterbegin', `
<svg class="symbols" aria-hidden="true" xmlns="http://www.w3.org/2000/svg">
  <symbol id="icon-grid" viewBox="0 0 24 24"><rect x="3.5" y="3.5" width="7" height="7" rx="1.4"/><rect x="13.5" y="3.5" width="7" height="7" rx="1.4"/><rect x="3.5" y="13.5" width="7" height="7" rx="1.4"/><rect x="13.5" y="13.5" width="7" height="7" rx="1.4"/></symbol>
  <symbol id="icon-search" viewBox="0 0 24 24"><circle cx="10.5" cy="10.5" r="6"/><path d="m15 15 5 5"/></symbol>
  <symbol id="icon-external" viewBox="0 0 24 24"><path d="M13 5h6v6m0-6-9 9m8-1v5a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/></symbol>
  <symbol id="icon-clock" viewBox="0 0 24 24"><circle cx="12" cy="12" r="8.5"/><path d="M12 7.5v5l3 1.6"/></symbol>
  <symbol id="icon-weather" viewBox="0 0 24 24"><path d="M11.5 3.5v2M3.5 11.5h2m1-5 1.4 1.4m8.9-1.4-1.4 1.4M7.3 13a4.3 4.3 0 0 1 7.1-4.7m-5.6 11h9.5a3 3 0 1 0-.5-6 4.5 4.5 0 0 0-8.5.8 2.6 2.6 0 1 0-.5 5.2Z"/></symbol>
  <symbol id="icon-note" viewBox="0 0 24 24"><path d="M6 3.5h9.4L19 7v13.5H6zM15 3.5v4h4M9 11h7m-7 4h7"/></symbol>
  <symbol id="icon-drive" viewBox="0 0 24 24"><rect x="4" y="5" width="16" height="6" rx="1.8"/><rect x="4" y="13" width="16" height="6" rx="1.8"/><path d="M7.5 8h.2m-.2 8h.2m3.8-8h5m-5 8h5"/></symbol>
  <symbol id="icon-image" viewBox="0 0 24 24"><rect x="4" y="4" width="16" height="16" rx="2"/><circle cx="9" cy="9" r="1.5"/><path d="m5 17 4.2-4.2 2.8 2.7 3.8-4.6 4.2 5.2"/></symbol>
  <symbol id="icon-wifi" viewBox="0 0 24 24"><path d="M4 9a12 12 0 0 1 16 0M7 12.5a7.5 7.5 0 0 1 10 0m-7 3.3a3 3 0 0 1 4 0m-2 3.4h.01"/></symbol>
  <symbol id="icon-link" viewBox="0 0 24 24"><path d="m8 15 8-8m-7 2 2.5-2.5a4 4 0 0 1 5.7 5.7l-2.5 2.5m.3 0-2.5 2.5a4 4 0 0 1-5.7-5.7l2.5-2.5"/></symbol>
  <symbol id="icon-code" viewBox="0 0 24 24"><path d="m8.5 7-5 5 5 5m7-10 5 5-5 5m-2-11-3 12"/></symbol>
  <symbol id="icon-sliders" viewBox="0 0 24 24"><path d="M4 7h8m4 0h4M4 17h4m4 0h8M12 4v6M8 14v6"/></symbol>
  <symbol id="icon-list" viewBox="0 0 24 24"><path d="M8 6h12M8 12h12M8 18h12M4 6h.1M4 12h.1M4 18h.1"/></symbol>
  <symbol id="icon-folder" viewBox="0 0 24 24"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></symbol>
  <symbol id="icon-user" viewBox="0 0 24 24"><circle cx="12" cy="7.6" r="3.4"/><path d="M5 20v-1.2a5 5 0 0 1 5-5h4a5 5 0 0 1 5 5V20"/></symbol>
  <symbol id="icon-arrow" viewBox="0 0 24 24"><path d="M5 12h14m-6-6 6 6-6 6"/></symbol>
  <symbol id="icon-back" viewBox="0 0 24 24"><path d="M19 12H5m6-6-6 6 6 6"/></symbol>
  <symbol id="icon-add" viewBox="0 0 24 24"><path d="M12 5v14M5 12h14"/></symbol>
  <symbol id="icon-move" viewBox="0 0 24 24"><path d="M9 4h.1m5.9 0h.1M9 12h.1m5.9 0h.1M9 20h.1m5.9 0h.1" stroke-width="2.8"/></symbol>
  <symbol id="icon-resize" viewBox="0 0 24 24"><path d="M19 10v9h-9m9-10L8 20"/></symbol>
  <symbol id="icon-monitor" viewBox="0 0 24 24"><rect x="3.5" y="4" width="17" height="12" rx="2"/><path d="M12 16v4m-4 .5h8"/></symbol>
  <symbol id="icon-phone" viewBox="0 0 24 24"><rect x="7" y="3" width="10" height="18" rx="2"/><path d="M11 17.5h2"/></symbol>
  <symbol id="icon-check" viewBox="0 0 24 24"><path d="m5 12 4.2 4.1L19 6.5"/></symbol>
  <symbol id="icon-close" viewBox="0 0 24 24"><path d="m6 6 12 12M18 6 6 18"/></symbol>
  <symbol id="icon-more" viewBox="0 0 24 24"><path d="M5 12h.1m6.9 0h.1m6.9 0h.1" stroke-width="2.8"/></symbol>
  <symbol id="icon-shield" viewBox="0 0 24 24"><path d="M12 3.5 20 7v4.5c0 4.2-3 7.5-8 9-5-1.5-8-4.8-8-9V7z"/><path d="m8.7 12 2.1 2.1 4.5-4.7"/></symbol>
</svg>
`);
