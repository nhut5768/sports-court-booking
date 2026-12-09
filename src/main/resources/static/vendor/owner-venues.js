(() => {
  'use strict';
  const selector=document.querySelector('[data-child-selector]');
  if(selector&&matchMedia('(max-width: 767px)').matches)selector.open=false;
  const mapInput=document.getElementById('venue-map');
  if(mapInput&&mapInput.dataset.locateUrl){
    const form=mapInput.form,status=document.getElementById('venue-map-status');
    const mapBox=form.querySelector('[data-pin-map]');
    const field=name=>form.querySelector('#venue-'+name);
    let last=mapInput.value.trim(),timer=0,seq=0,map=null,marker=null;
    const say=(text,bad)=>{status.hidden=!text;status.textContent=text||'';status.classList.toggle('is-error',!!bad);};
    const coords=value=>{const m=/^\s*(-?\d{1,3}(?:\.\d+)?)\s*[,;\s]\s*(-?\d{1,3}(?:\.\d+)?)\s*$/.exec(value||'');return m?[Number(m[1]),Number(m[2])]:null;};
    const ensureMap=()=>{
      if(map||!mapBox||!window.L)return map;
      map=L.map(mapBox,{scrollWheelZoom:false}).setView([10.7769,106.7009],12);
      L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,
        attribution:'&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>'}).addTo(map);
      map.on('click',event=>moveTo(event.latlng));
      if(window.ResizeObserver)new ResizeObserver(()=>map.invalidateSize()).observe(mapBox);
      return map;
    };
    const place=(lat,lng,zoom)=>{
      if(!ensureMap())return;
      if(marker)marker.setLatLng([lat,lng]);
      else{
        marker=L.marker([lat,lng],{draggable:true,autoPan:true,title:'Vị trí sân – kéo để chỉnh'}).addTo(map);
        marker.on('dragend',()=>moveTo(marker.getLatLng()));
      }
      map.setView([lat,lng],zoom||Math.max(map.getZoom(),17));
    };
    const moveTo=point=>{
      place(point.lat,point.lng,map.getZoom());
      mapInput.value=point.lat.toFixed(6)+', '+point.lng.toFixed(6);
      locate(true);
    };
    const locate=async moved=>{
      clearTimeout(timer);
      const value=mapInput.value.trim();
      if(value===last&&moved!==true)return;
      last=value;
      const id=++seq;
      if(!value){say('');return;}
      say(moved===true?'Đang cập nhật địa chỉ theo ghim mới…':'Đang đọc vị trí và địa chỉ từ Google Maps…');
      try{
        const response=await fetch(mapInput.dataset.locateUrl+'?link='+encodeURIComponent(value),{headers:{Accept:'application/json'},credentials:'same-origin'});
        const data=await response.json();
        if(id!==seq)return;
        if(!response.ok){say(data.message||'Không đọc được link này.',true);return;}
        mapInput.value=data.mapLocation;last=data.mapLocation;
        if(data.address)field('address').value=data.address;
        if(data.area)field('area').value=data.area;
        if(data.name&&!field('name').value.trim())field('name').value=data.name;
        const pin=coords(data.mapLocation);
        if(pin)place(pin[0],pin[1],moved===true?map.getZoom():17);
        const where=[data.address,data.area].filter(Boolean).join(' · ');
        say((data.approximate?'Link không có tọa độ nên vị trí được ghim theo địa chỉ và có thể lệch: kéo ghim tới đúng chỗ sân. '
          :moved===true?'Đã chuyển ghim. ':'Đã ghim vị trí. ')
          +(where?'Địa chỉ: '+where+'. Kiểm tra lại số nhà nếu cần.':'Không tìm được địa chỉ, vui lòng nhập tay.'),!data.address);
      }catch(e){
        if(id===seq)say('Chưa đọc được link lúc này. Bạn vẫn có thể bấm Lưu, hệ thống sẽ tự điền địa chỉ khi lưu.',true);
      }
    };
    mapInput.addEventListener('paste',()=>setTimeout(locate,0));
    mapInput.addEventListener('change',locate);
    mapInput.addEventListener('input',()=>{clearTimeout(timer);timer=setTimeout(locate,800);});
    const saved=coords(last);
    if(saved)place(saved[0],saved[1],17);else ensureMap();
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
