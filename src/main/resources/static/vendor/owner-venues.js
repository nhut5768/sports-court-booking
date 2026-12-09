(() => {
  'use strict';
  const selector=document.querySelector('[data-child-selector]');
  if(selector&&matchMedia('(max-width: 767px)').matches)selector.open=false;
  const mapInput=document.getElementById('venue-map');
  if(mapInput&&mapInput.dataset.locateUrl){
    const form=mapInput.form,status=document.getElementById('venue-map-status');
    const preview=form.querySelector('[data-map-preview]');
    const field=name=>form.querySelector('#venue-'+name);
    let last=mapInput.value.trim(),timer=0,seq=0;
    const say=(text,bad)=>{status.hidden=!text;status.textContent=text||'';status.classList.toggle('is-error',!!bad);};
    const locate=async()=>{
      clearTimeout(timer);
      const value=mapInput.value.trim();
      if(value===last)return;
      last=value;
      const id=++seq;
      if(!value){say('');return;}
      say('Đang đọc vị trí và địa chỉ từ Google Maps…');
      try{
        const response=await fetch(mapInput.dataset.locateUrl+'?link='+encodeURIComponent(value),{headers:{Accept:'application/json'},credentials:'same-origin'});
        const data=await response.json();
        if(id!==seq)return;
        if(!response.ok){say(data.message||'Không đọc được link này.',true);return;}
        mapInput.value=data.mapLocation;last=data.mapLocation;
        if(data.address)field('address').value=data.address;
        if(data.area)field('area').value=data.area;
        if(data.name&&!field('name').value.trim())field('name').value=data.name;
        if(preview&&data.embedUrl){preview.querySelector('iframe').src=data.embedUrl;preview.hidden=false;}
        const where=[data.address,data.area].filter(Boolean).join(' · ');
        say((data.approximate?'Link không có tọa độ nên vị trí được ghim theo địa chỉ, hãy xem bản đồ bên dưới. ':'Đã ghim vị trí. ')
          +(where?'Địa chỉ: '+where+'. Kiểm tra lại số nhà nếu cần.':'Không tìm được địa chỉ, vui lòng nhập tay.'),!data.address);
      }catch(e){
        if(id===seq)say('Chưa đọc được link lúc này. Bạn vẫn có thể bấm Lưu, hệ thống sẽ tự điền địa chỉ khi lưu.',true);
      }
    };
    mapInput.addEventListener('paste',()=>setTimeout(locate,0));
    mapInput.addEventListener('change',locate);
    mapInput.addEventListener('input',()=>{clearTimeout(timer);timer=setTimeout(locate,800);});
  }
  const panel=document.querySelector('[data-venue-dialog]');
  if(!panel)return;
  const close=panel.querySelector('.venue-dialog-close');
  panel.addEventListener('cancel',event=>{event.preventDefault();location.assign(close.href);});
  if(typeof panel.showModal==='function'){
    panel.removeAttribute('open');panel.showModal();
    document.body.classList.add('venue-panel-open');
  }
})();
