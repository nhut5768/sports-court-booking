(() => {
  'use strict';
  const selector=document.querySelector('[data-child-selector]');
  if(selector&&matchMedia('(max-width: 767px)').matches)selector.open=false;
  const panel=document.querySelector('[data-venue-dialog]');
  if(!panel)return;
  const close=panel.querySelector('.venue-dialog-close');
  panel.addEventListener('cancel',event=>{event.preventDefault();location.assign(close.href);});
  if(typeof panel.showModal==='function'){
    panel.removeAttribute('open');panel.showModal();
    document.body.classList.add('venue-panel-open');
  }
})();
