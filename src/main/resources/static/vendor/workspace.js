(() => {
 'use strict';
 const nav=document.getElementById('workspace-nav'),open=document.querySelector('[data-workspace-open]'),scrim=document.querySelector('.workspace-scrim');let lastFocus;
 function drawer(show){if(!nav)return;if(show)lastFocus=document.activeElement;document.body.classList.toggle('workspace-nav-open',show);open?.setAttribute('aria-expanded',String(show));if(scrim)scrim.hidden=!show;if(show)nav.querySelector('.workspace-close')?.focus();else lastFocus?.focus();}
 open?.addEventListener('click',()=>drawer(true));document.querySelectorAll('[data-workspace-close]').forEach(b=>b.addEventListener('click',()=>drawer(false)));
 const collapse=document.querySelector('[data-workspace-collapse]');collapse?.addEventListener('click',()=>{const small=document.body.classList.toggle('workspace-collapsed');collapse.textContent=small?'›':'‹';collapse.setAttribute('aria-label',small?'Mở rộng menu':'Thu gọn menu');});
 // Menu search: hides links that do not match (accents ignored); Enter opens the first match; Ctrl/Cmd+K focuses it.
 const filter=nav?.querySelector('[data-ws-filter]'),empty=nav?.querySelector('[data-ws-empty]'),fold=s=>s.normalize('NFD').replace(/[̀-ͯ]/g,'').replace(/đ/g,'d').toLowerCase().trim();
 function applyFilter(){const q=fold(filter.value);let shown=0;nav.querySelectorAll('.ws-panel nav').forEach(group=>{let any=false;group.querySelectorAll('a').forEach(a=>{const hit=!q||fold(a.textContent).includes(q);a.hidden=!hit;if(hit){any=true;shown++;}});group.hidden=!any;const title=group.previousElementSibling;if(title?.classList.contains('workspace-section'))title.hidden=!any;});if(empty)empty.hidden=shown>0;}
 filter?.addEventListener('input',applyFilter);
 filter?.addEventListener('keydown',event=>{if(event.key==='Enter'){const first=[...nav.querySelectorAll('.ws-panel nav a')].find(a=>!a.hidden);if(first){event.preventDefault();first.click();}}else if(event.key==='Escape'&&filter.value){event.stopPropagation();filter.value='';applyFilter();}});
 document.addEventListener('keydown',event=>{if(!filter||!(event.ctrlKey||event.metaKey)||event.key.toLowerCase()!=='k')return;event.preventDefault();if(document.body.classList.contains('workspace-collapsed'))collapse?.click();if(!filter.getClientRects().length)drawer(true);filter.focus();filter.select();});
 // Account popover in the profile card: closes on an outside click or Escape.
 const profileMenu=nav?.querySelector('.ws-profile-menu');
 if(profileMenu){document.addEventListener('click',event=>{if(profileMenu.open&&!profileMenu.contains(event.target))profileMenu.open=false;});profileMenu.addEventListener('keydown',event=>{if(event.key==='Escape'&&profileMenu.open){event.stopPropagation();profileMenu.open=false;profileMenu.querySelector('summary').focus();}});}
 // Rail caption: the name of the current page, read from the active link.
 const caption=nav?.querySelector('[data-ws-current]'),activeLink=nav?.querySelector('nav a[aria-current=page] > span');if(caption&&activeLink)caption.textContent=activeLink.textContent.trim();
 document.addEventListener('keydown',event=>{if(event.key==='Escape')drawer(false);if(event.key==='Tab'&&document.body.classList.contains('workspace-nav-open')){const list=[...nav.querySelectorAll('a,button,input')].filter(e=>e.getClientRects().length),first=list[0],last=list.at(-1);if(event.shiftKey&&document.activeElement===first){event.preventDefault();last.focus();}else if(!event.shiftKey&&document.activeElement===last){event.preventDefault();first.focus();}}});
 document.querySelectorAll('[data-money-chart]').forEach(chart=>{const bars=[...chart.querySelectorAll('[data-value]')],max=Math.max(...bars.map(b=>Number(b.dataset.value)),1);bars.forEach(bar=>bar.querySelector('i').style.height=Math.max(4,Number(bar.dataset.value)/max*150)+'px');});
 document.querySelectorAll('.table-responsive').forEach(region=>{
  region.tabIndex=0;region.setAttribute('role','region');region.setAttribute('aria-label',region.querySelector('caption')?.textContent.trim()||'Bảng dữ liệu');
  const table=region.querySelector('table');if(!nav||!table||region.closest('.chart-data'))return;
  table.classList.add('workspace-data-table');const labels=[...table.querySelectorAll('thead th')].map(t=>t.textContent.trim());
  table.querySelectorAll('tbody tr').forEach(row=>[...row.children].forEach((cell,index)=>{if(cell.colSpan>1)return;cell.dataset.label ||= labels[index]||'Thao tác';}));
 });
 document.querySelector('[data-return-previous]')?.addEventListener('click',()=>{if(history.length>1&&document.referrer.startsWith(location.origin))history.back();else location.href='/';});
 document.querySelectorAll('[data-reject-owner]').forEach(button=>{button.addEventListener('click',event=>{const reason=button.form.querySelector('[name=reason]');if(!reason.value.trim()){event.preventDefault();reason.setCustomValidity('Nhập lý do từ chối hồ sơ.');reason.reportValidity();reason.focus();return;}reason.setCustomValidity('');if(!confirm('Từ chối hồ sơ '+button.dataset.account+'?\nLý do: '+reason.value))event.preventDefault();});button.form.querySelector('[name=reason]')?.addEventListener('input',e=>e.target.setCustomValidity(''));});
})();
