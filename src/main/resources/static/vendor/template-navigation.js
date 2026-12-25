/* Navigation enhancement only; authentication and actions remain server-owned. */
(() => {
  'use strict';
  const current = window.location.pathname,view=new URLSearchParams(location.search).get('view')||'overview';
  const sideActive=[];
  document.querySelectorAll('.nav-links > a, .workspace-nav nav a').forEach(link => {
    const target = new URL(link.href, window.location.href);
    if (target.origin !== window.location.origin || target.hash) return;
    let active=target.pathname===current;
    if(link.closest('.workspace-nav')){
      if(link.dataset.view)active=(current==='/owner'&&link.dataset.view===view)||(link.dataset.view==='courts'&&(current.startsWith('/owner/courts/')||current.startsWith('/owner/venues')))||(link.dataset.view==='bookings'&&current.startsWith('/owner/bookings/'))||(link.dataset.view==='overview'&&['/owner/application','/owner/terms'].includes(current));
      else if(target.pathname==='/admin')active=current==='/admin'&&!location.search;
      else if(target.pathname==='/admin/accounts')active=current.startsWith('/admin/accounts')||(current==='/admin'&&!!location.search);
      else if(target.pathname==='/admin/revenue')active=current.startsWith('/admin/revenue')&&!current.startsWith('/admin/revenue/settings');
      else active=active||current.startsWith(target.pathname+'/');
    }
    if(active&&link.closest('.workspace-nav'))sideActive.push([target.pathname.length,link]);
    else if(active){link.classList.add('sn-active');link.setAttribute('aria-current','page');}
  });
  // Cột menu: chỉ sáng mục khớp đường dẫn dài nhất (vd. /teammates/profile không sáng cả /teammates).
  const best=Math.max(0,...sideActive.map(([n])=>n));
  sideActive.filter(([n])=>n===best).forEach(([,link])=>{link.classList.add('sn-active');link.setAttribute('aria-current','page');});
})();
