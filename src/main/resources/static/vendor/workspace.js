(() => {
 'use strict';
 const nav=document.getElementById('workspace-nav'),open=document.querySelector('[data-workspace-open]'),scrim=document.querySelector('.workspace-scrim');let lastFocus;
 function drawer(show){if(!nav)return;if(show)lastFocus=document.activeElement;document.body.classList.toggle('workspace-nav-open',show);open?.setAttribute('aria-expanded',String(show));if(scrim)scrim.hidden=!show;if(show)nav.querySelector('.workspace-close')?.focus();else lastFocus?.focus();}
 open?.addEventListener('click',()=>drawer(true));document.querySelectorAll('[data-workspace-close]').forEach(b=>b.addEventListener('click',()=>drawer(false)));
 const collapse=document.querySelector('[data-workspace-collapse]');collapse?.addEventListener('click',()=>{const small=document.body.classList.toggle('workspace-collapsed');collapse.textContent=small?'›':'‹';collapse.setAttribute('aria-label',small?'Mở rộng menu':'Thu gọn menu');});
 document.addEventListener('keydown',event=>{if(event.key==='Escape')drawer(false);if(event.key==='Tab'&&document.body.classList.contains('workspace-nav-open')){const list=[...nav.querySelectorAll('a,button')].filter(e=>e.getClientRects().length),first=list[0],last=list.at(-1);if(event.shiftKey&&document.activeElement===first){event.preventDefault();last.focus();}else if(!event.shiftKey&&document.activeElement===last){event.preventDefault();first.focus();}}});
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
