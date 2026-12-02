(() => {
  const choices=[...document.querySelectorAll('input[form="multi-hours"][name="hours"]')];
  const summary=document.getElementById('multi-summary'),submit=document.getElementById('multi-submit');
  const money=n=>new Intl.NumberFormat('vi-VN').format(n)+' VNĐ';
  function update(){const selected=choices.filter(c=>c.checked);const total=selected.reduce((s,c)=>s+Number(c.dataset.price),0);const deposit=selected.reduce((s,c)=>s+Math.min(Number(c.dataset.price),Math.ceil(Number(c.dataset.price)*.5/1000)*1000),0);if(summary)summary.textContent=selected.length?`${selected.length} giờ · Tổng ${money(total)} · Cọc ${money(deposit)}`:'Chưa chọn giờ';if(submit)submit.disabled=!selected.length;}
  choices.forEach(c=>c.addEventListener('change',update));
  const date=document.getElementById('date');
  const key='san-nha-hours:'+location.pathname+':'+(date?.value||'');
  try{const saved=JSON.parse(sessionStorage.getItem(key)||'[]');choices.forEach(c=>{if(saved.includes(c.value))c.checked=true;});}catch{}
  choices.forEach(c=>c.addEventListener('change',()=>{try{sessionStorage.setItem(key,JSON.stringify(choices.filter(c=>c.checked).map(c=>c.value)));}catch{}}));
  date?.addEventListener('change',()=>{choices.forEach(c=>c.checked=false);update();if(date.checkValidity())date.form.requestSubmit();});
  // Keys include both court and date; only still-bookable checkboxes are restored.
  window.addEventListener('pageshow',update);update();
  const clock=document.querySelector('[data-hold-until]');
  if(clock){const base=Number(clock.dataset.serverNow),deadline=Number(clock.dataset.holdUntil),began=performance.now();const tick=()=>{const seconds=Math.max(0,Math.ceil((deadline-base-(performance.now()-began))/1000));clock.textContent=seconds?`Còn ${Math.floor(seconds/60)}:${String(seconds%60).padStart(2,'0')} để báo chuyển cọc`:'Đã hết hạn giữ chỗ. Lịch sẽ được giải phóng tự động.';if(!seconds){document.querySelectorAll('[data-hold-action]').forEach(b=>b.disabled=true);clearInterval(timer);}};const timer=setInterval(tick,1000);tick();}
})();
