(function(){
  if(window.__td)return;window.__td=1;window.TDAds=window.TDAds!==false;
  try{Object.defineProperty(document,'hidden',{get:function(){return false}});
      Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'}});}catch(e){}
  document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation()},true);
  var st=document.createElement('style');
  st.textContent='ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-slot,ytm-statement-banner-renderer,ad-slot-renderer,ytm-ad-slot-renderer,.video-ads,ytm-brand-video-singleton-renderer,#masthead-ad,.ytp-ad-overlay-slot,ytm-banner-promo-renderer{display:none!important}';
  document.documentElement.appendChild(st);
  var inAd=false,wasMuted=false,lastInt=0;
  ['touchstart','click','keydown','pointerdown'].forEach(function(n){document.addEventListener(n,function(){lastInt=Date.now()},true)});
  document.addEventListener('pause',function(e){
    var v=e.target;if(!v||v.tagName!=='VIDEO')return;
    if(Date.now()-lastInt>2500&&!v.ended&&(!isFinite(v.duration)||v.currentTime<v.duration-1)){setTimeout(function(){try{v.play()}catch(x){}},150)}
  },true);
  try{window.addEventListener('blur',function(e){e.stopImmediatePropagation()},true);document.hasFocus=function(){return true}}catch(e){}
  window.__tdCmd=function(c){
    lastInt=Date.now();var v=document.querySelector('video');if(!v)return;
    if(c==='toggle'){v.paused?v.play():v.pause()}
    else if(c.indexOf('seek:')===0){if(isFinite(v.duration))v.currentTime=v.duration*parseFloat(c.slice(5))}
    else if(c==='next'){var b=document.querySelector('.ytp-next-button,.player-controls-next,button[aria-label*="Next"],button[aria-label*="Sonraki"]');if(b)b.click();else if(isFinite(v.duration))v.currentTime=v.duration}
    else if(c==='prev'){v.currentTime=0}
  };
  setInterval(function(){
    var v=document.querySelector('video');
    if(window.TDAds&&v){
      var ad=document.querySelector('.ad-showing,.ytp-ad-player-overlay,.ytp-ad-player-overlay-layout,.ytp-ad-text');
      var skip=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button-container button');
      if(skip)skip.click();
      if(ad){
        if(!inAd){inAd=true;wasMuted=v.muted;try{YT.ad()}catch(e){}}
        v.muted=true;v.playbackRate=16;
        if(isFinite(v.duration)&&v.duration>0&&v.currentTime<v.duration-0.2){try{v.currentTime=v.duration-0.1}catch(e){}}
      }else if(inAd){inAd=false;v.muted=wasMuted;v.playbackRate=1}
    }
    try{YT.state((document.title||'').replace(/ - YouTube$/,''),v?v.currentTime:0,(v&&isFinite(v.duration))?v.duration:0,v?!v.paused:false)}catch(e){}
  },600);
})();
