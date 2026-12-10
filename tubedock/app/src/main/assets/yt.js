(function(){
  if(window.__td)return;window.__td=1;window.TDAds=window.TDAds!==false;
  try{Object.defineProperty(document,'hidden',{get:function(){return false}});
      Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'}});}catch(e){}
  document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation()},true);
  /* --- Reklam verisini sayfaya gelmeden temizle --- */
  var AD_KEYS=['adPlacements','playerAds','adSlots','adBreakHeartbeatParams','adBreakParams'];
  function hasAd(e){
    if(!e||typeof e!=='object')return false;
    if(e.adSlotRenderer||e.promotedSparklesWebRenderer||e.promotedSparklesTextSearchRenderer||e.promotedVideoRenderer||e.compactPromotedVideoRenderer||e.displayAdRenderer||e.statementBannerRenderer||e.bannerPromoRenderer||e.brandVideoSingletonRenderer||e.inFeedAdLayoutRenderer||e.adSlotRendererV2)return true;
    var c=e.richItemRenderer&&e.richItemRenderer.content;
    if(c&&(c.adSlotRenderer||c.promotedSparklesWebRenderer||c.displayAdRenderer||c.inFeedAdLayoutRenderer))return true;
    var it=e.itemSectionRenderer&&e.itemSectionRenderer.contents;
    if(it&&it.length&&it.every&&it.every(hasAd))return true;
    return false;
  }
  function clean(o,d){
    if(!o||typeof o!=='object'||d>14)return o;
    if(Array.isArray(o)){
      for(var i=o.length-1;i>=0;i--){if(hasAd(o[i]))o.splice(i,1);else clean(o[i],d+1)}
    }else{
      if(window.TDAds!==false)for(var j=0;j<AD_KEYS.length;j++){if(AD_KEYS[j] in o)delete o[AD_KEYS[j]]}
      for(var k in o){if(Object.prototype.hasOwnProperty.call(o,k))clean(o[k],d+1)}
    }
    return o;
  }
  try{
    var _jp=JSON.parse;
    JSON.parse=function(){var r=_jp.apply(this,arguments);try{if(window.TDAds!==false&&r&&typeof r==='object')clean(r,0)}catch(e){}return r};
    var _rj=Response.prototype.json;
    Response.prototype.json=function(){return _rj.call(this).then(function(r){try{if(window.TDAds!==false)clean(r,0)}catch(e){}return r})};
    ['ytInitialPlayerResponse','ytInitialData'].forEach(function(n){
      var val;try{val=window[n]}catch(e){}
      Object.defineProperty(window,n,{configurable:true,get:function(){return val},set:function(v){try{if(window.TDAds!==false)clean(v,0)}catch(e){}val=v}});
    });
  }catch(e){}
  var st=document.createElement('style');
  st.textContent='ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-slot,ytm-statement-banner-renderer,ad-slot-renderer,ytm-ad-slot-renderer,.video-ads,ytm-brand-video-singleton-renderer,#masthead-ad,.ytp-ad-overlay-slot,ytm-banner-promo-renderer,ytm-companion-ad-renderer,ad-slot-renderer,ytm-rich-item-renderer:has(ad-slot-renderer),ytm-rich-item-renderer:has(ytm-ad-slot-renderer),ytm-item-section-renderer:has(ad-slot-renderer),ytm-item-section-renderer:has(ytm-promoted-sparkles-web-renderer),ytm-item-section-renderer:has(ytm-promoted-video-renderer),ytm-item-section-renderer:has(ytm-ad-slot-renderer),ytm-promoted-sparkles-text-search-renderer{display:none!important}';
  document.documentElement.appendChild(st);
  var inAd=false,wasMuted=false,lastInt=0;
  function chName(){var e=document.querySelector('.slim-owner-channel-name,ytm-slim-owner-renderer .yt-core-attributed-string,ytm-slim-owner-renderer a,ytm-reel-player-header-renderer .reel-player-header-channel-title,.player-controls-channel-name');return e?(e.textContent||'').trim():''}
  function vidId(){try{var u=new URL(location.href),v=u.searchParams.get('v');if(v)return v;var m=u.pathname.match(/\/shorts\/([\w-]{6,})/);return m?m[1]:''}catch(e){return ''}}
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
    try{YT.state((document.title||'').replace(/ - YouTube$/,''),chName(),vidId(),v?v.currentTime:0,(v&&isFinite(v.duration))?v.duration:0,v?!v.paused:false)}catch(e){}
  },600);
})();
