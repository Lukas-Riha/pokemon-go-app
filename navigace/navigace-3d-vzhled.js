// VZHLED 3D navigace: barvy mapy a všechny 3D modely. Upravuje se tady a v navigace-3d.css;
// logika navigace je v navigace.html a tenhle soubor ji nezná.
// Modely: jednotka = výška postavy, z = nahoru, postavy koukají na +y (sever), stojí na z = 0.
window.NAV_VZHLED={
/* Fáze dne: den, zlata (nízké slunce), noc. Klíče v "vrstvy" jsou jména vrstev mapového podkladu. */
faze:{
  den:{vrstvy:{background:'#eef1ed',water:'#86caf0',park:'#a3e1bf','landcover-wood':'#7bcaaa','landcover-grass':'#c4ead0','landcover-grass-park':'#a3e1bf',
    building:'#e0d5c8','landuse-school':'#f6e6c4','landuse-hospital':'#f8d9d9','landuse-cemetery':'#cfe3bd',
    'highway-path':'#bd8a6b','highway-minor':'#ffffff','highway-secondary-tertiary':'#ffe083','highway-primary':'#ffc65c','highway-trunk':'#ffb04a','highway-motorway':'#ff9a5a'},
    okrajCest:'#b2bfc9',domy:'#e8e5e3',obloha:['#a9d6f5','#eaf3f8','#eef1ed'],svetlo:['#ffffff',.35],obloha3d:['#ffffff','#a4bcca',2.1],slunce3d:['#fff6e4',1.9]},
  zlata:{vrstvy:{background:'#f8dfd3',water:'#769fc1',park:'#bbcd9d','landcover-wood':'#8eb097','landcover-grass':'#d9dbaa','landcover-grass-park':'#bbcd9d',
    building:'#e6c9ac','landuse-school':'#f5dcb0','landuse-hospital':'#f3cbbd','landuse-cemetery':'#d5d3a4',
    'highway-path':'#b87c5c','highway-minor':'#fff8ec','highway-secondary-tertiary':'#ffd27a','highway-primary':'#ffb457','highway-trunk':'#ff9f48','highway-motorway':'#ff8a50'},
    okrajCest:'#c08e8d',domy:'#f2c8bc',obloha:['#b590ca','#ffbb90','#f8dfd3'],svetlo:['#ffdfbd',.5],obloha3d:['#ffe8dd','#a181a3',1.8],slunce3d:['#ffbe86',2.5]},
  noc:{tma:true,plocha:'#192442',cara:'#405276',text:'#c5d0dc',obrysTextu:'#121832',
    vrstvy:{background:'#121832',water:'#12466b',park:'#103e42','landcover-wood':'#103339','landcover-grass':'#154447','landcover-grass-park':'#103e42',
    building:'#222d3b','highway-path':'#7d6a5c','highway-minor':'#405276','highway-secondary-tertiary':'#6b6038','highway-primary':'#7d6632','highway-trunk':'#86652f','highway-motorway':'#8d5a30'},
    okrajCest:'#0f151d',domy:'#40517b',okna:{zed:'#40517b',tmave:'#192445',sviti:['#ffd97a','#ffc257','#fff0b8'],kolik:.39},
    obloha:['#090e29','#423a78','#121832'],svetlo:['#c6ceff',.25],obloha3d:['#e0eaff','#6573a1',2.05],slunce3d:['#cfdcff',1.1]}
},
modely:function(T){
// slepí tvary různých barev do jednoho modelu: [tvar, barva, x,y,z, otočení x,y,z, měřítko]
function slep(casti){
  var poz=[],nor=[],bar=[];
  casti.forEach(function(c){
    var g=c[0].index?c[0].toNonIndexed():c[0].clone(),b=new T.Color(c[1]),M=new T.Matrix4(),me=c[8]||[1,1,1];
    M.compose(new T.Vector3(c[2]||0,c[3]||0,c[4]||0),new T.Quaternion().setFromEuler(new T.Euler(c[5]||0,c[6]||0,c[7]||0)),new T.Vector3(me[0],me[1],me[2]));
    g.applyMatrix4(M);
    var p=g.attributes.position.array,n=g.attributes.normal.array;
    for(var i=0;i<p.length;i++){poz.push(p[i]);nor.push(n[i]);}
    for(i=0;i<p.length/3;i++)bar.push(b.r,b.g,b.b);
  });
  var v=new T.BufferGeometry();
  v.setAttribute('position',new T.Float32BufferAttribute(poz,3));v.setAttribute('normal',new T.Float32BufferAttribute(nor,3));v.setAttribute('color',new T.Float32BufferAttribute(bar,3));
  return v;
}
function hranate(g){g=g.index?g.toNonIndexed():g;g.computeVertexNormals();return g;}   // ostré plošky
function kvadr(x,y,z){return new T.BoxGeometry(x,y,z);}
function koule(r){return new T.SphereGeometry(r,10,7);}
function valec(a,b,v,n){var g=new T.CylinderGeometry(a,b,v,n||18);g.rotateX(Math.PI/2);return g;}   // stojí na výšku
function kapsle(r,v){var g=new T.CapsuleGeometry(r,v,3,8);g.rotateX(Math.PI/2);return g;}
function kuzel(r,v,n){var g=new T.ConeGeometry(r,v,n||14);g.rotateX(Math.PI/2);return g;}

/* postavy: výška asi 1, koukají na sever (+y); končetiny se kývou při chůzi */
function model(casti,klouby){
  var g=new T.Group(),mat=new T.MeshLambertMaterial({vertexColors:true});g.klouby=[];
  g.add(new T.Mesh(slep(casti),mat));
  klouby.forEach(function(k){var x=new T.Group();x.position.set(k.x,k.y||0,k.z);x.smer=k.smer;x.osa=k.osa||'x';x.add(new T.Mesh(slep(k.casti),mat));g.add(x);g.klouby.push(x);});
  g.traverse(function(o){o.frustumCulled=false;});
  return g;
}
var MODELY={
  batuzkar:function(){
    var kuze='#f0c19c',bunda='#ff533e',kalhoty='#2b3d5b';
    function noha(x,s){return {x:x,z:.36,smer:s,casti:[[kapsle(.062,.2),kalhoty,0,0,-.15],[kvadr(.12,.2,.08),'#f4f7fa',0,.03,-.32]]};}
    function ruka(x,s){return {x:x,z:.62,smer:s,casti:[[kapsle(.048,.17),bunda,0,0,-.11],[koule(.052),kuze,0,0,-.24]]};}
    return model([[kapsle(.145,.17),bunda,0,0,.5],[new T.TorusGeometry(.1,.035,8,16),'#ffd34d',0,0,.68],[koule(.165),kuze,0,.01,.83],
      [new T.SphereGeometry(.19,12,6,0,6.3,0,1.45),'#1561c5',0,0,.85,Math.PI/2],[valec(.195,.19,.068,16),'#15345c',0,0,.865],[koule(.058),'#ffffff',0,0,1.05],
      [koule(.02),'#222222',-.06,.16,.84],[koule(.02),'#222222',.06,.16,.84],
      [kvadr(.29,.13,.3),'#143760',0,-.18,.54],[kvadr(.18,.05,.13),'#17c7bd',0,-.265,.48],[kvadr(.06,.018,.06),'#fff4ca',0,-.294,.49,0,.785],
      [valec(.058,.058,.34),'#ffc42e',0,-.19,.72,0,Math.PI/2],
      [valec(.06,.06,.035),'#653748',-.1,-.19,.72,0,Math.PI/2],[valec(.06,.06,.035),'#653748',.1,-.19,.72,0,Math.PI/2]],
      [noha(-.075,1),noha(.075,-1),ruka(-.2,-1),ruka(.2,1)]);
  },
  liska:function(){
    var o='#ff6828',b='#fff4e6',t='#352638';
    function noha(x,s){return {x:x,z:.28,smer:s,casti:[[kapsle(.055,.14),o,0,0,-.11],[koule(.065),t,0,.02,-.22]]};}
    function ruka(x,s){return {x:x,z:.52,smer:s,casti:[[kapsle(.042,.12),o,0,0,-.09],[koule(.05),t,0,0,-.18]]};}
    return model([[kapsle(.14,.14),o,0,0,.43],[koule(.12),b,0,.055,.42],[koule(.185),o,0,0,.74,0,0,0,[1.1,1,.92]],[koule(.1),b,0,.12,.69],
      [kuzel(.06,.13),b,0,.21,.7,-Math.PI/2],[koule(.026),t,0,.28,.7],[koule(.022),t,-.08,.165,.78],[koule(.022),t,.08,.165,.78],
      [kuzel(.098,.23,5),o,-.11,0,.96],[kuzel(.098,.23,5),o,.11,0,.96],[kuzel(.048,.108,5),t,-.11,0,1.04],[kuzel(.048,.108,5),t,.11,0,1.04],
      [new T.TorusGeometry(.15,.048,6,12),'#1561c5',0,0,.59]],
      [noha(-.075,1),noha(.075,-1),ruka(-.17,-1),ruka(.17,1),
       {x:0,y:-.12,z:.32,smer:.5,osa:'z',casti:[[koule(.1),o,0,-.12,.085,-.58,0,.32,[1.12,2,1.12]],[koule(.085),b,.07,-.29,.21,-.68,0,.32,[1,1.4,1]]]}]);
  },
  robot:function(){
    var s='#dfe7ef',m='#21426a',z='#46ffda';
    function noha(x,q){return {x:x,z:.3,smer:q,casti:[[valec(.04,.04,.2),m,0,0,-.1],[kvadr(.13,.2,.08),s,0,.03,-.25]]};}
    function ruka(x,q){return {x:x,z:.58,smer:q,casti:[[valec(.035,.035,.2),m,0,0,-.1],[koule(.06),s,0,0,-.22]]};}
    return model([[kvadr(.34,.24,.32),s,0,0,.47],[kvadr(.2,.02,.14),z,0,.125,.49],[valec(.05,.05,.08),m,0,0,.66],[kvadr(.36,.28,.26),s,0,0,.82],
      [kvadr(.28,.02,.15),'#16202c',0,.145,.83],[koule(.028),z,-.07,.155,.84],[koule(.028),z,.07,.155,.84],[valec(.012,.012,.14),m,0,0,1.01],[koule(.04),'#ff5470',0,0,1.1],
      [kvadr(.26,.02,.1),m,0,-.14,.83],[kvadr(.15,.025,.04),z,0,-.15,.83],
      [valec(.073,.073,.06),m,-.2,0,.82,0,Math.PI/2],[valec(.073,.073,.06),m,.2,0,.82,0,Math.PI/2],
      [kvadr(.16,.02,.06),z,0,-.225,.49],[kvadr(.24,.1,.24),m,0,-.17,.48],[valec(.045,.06,.12),'#ffc42e',-.06,-.18,.33],[valec(.045,.06,.12),'#ffc42e',.06,-.18,.33]],
      [noha(-.09,1),noha(.09,-1),ruka(-.23,-1),ruka(.23,1)]);
  },
  auto:function(){
    var c=[[kvadr(.56,1.1,.22),'#ff533e',0,0,.24],[kvadr(.5,.58,.2),'#2a3b50',0,-.06,.44],[kvadr(.33,.31,.02),'#426385',0,-.05,.582],[kvadr(.49,.08,.04),'#152944',0,-.425,.37],[kvadr(.47,.5,.05),'#ff533e',0,-.06,.555],
      [kvadr(.12,.03,.07),'#fff3b0',-.18,.55,.27],[kvadr(.12,.03,.07),'#fff3b0',.18,.55,.27],[kvadr(.12,.03,.07),'#ff2d3f',-.18,-.55,.28],[kvadr(.12,.03,.07),'#ff2d3f',.18,-.55,.28],[kvadr(.2,.03,.08),'#ffffff',0,-.55,.2]];
    [[-.27,.34],[.27,.34],[-.27,-.34],[.27,-.34]].forEach(function(k){c.push([valec(.13,.13,.1),'#1b1f25',k[0],k[1],.13,0,Math.PI/2],[valec(.06,.06,.11),'#c5ced8',k[0],k[1],.13,0,Math.PI/2]);});
    return model(c,[]);
  }
};
function tramvaj(){
  var c=[[kvadr(1.25,.4,.42),'#d92f36',0,0,.36],[kvadr(1.26,.41,.15),'#f7efe0',0,0,.46],[kvadr(1.2,.36,.07),'#f7efe0',0,0,.6],[valec(.012,.012,.2),'#333333',0,0,.72],[kvadr(.3,.02,.02),'#333333',0,0,.82]];
  [-.45,-.15,.15,.45].forEach(function(x){c.push([kvadr(.2,.43,.13),'#24374c',x,0,.46]);});
  [-.38,.38].forEach(function(x){c.push([kvadr(.3,.3,.14),'#22262c',x,0,.1]);});
  [-.604,.604].forEach(function(x){c.push([kvadr(.065,.34,.15),'#24374c',x,0,.46],[kvadr(.07,.22,.045),'#ffe595',x,0,.29]);});
  return slep(c);
}
function krystal(){
  // Dva prstence a špičky. Střídání odstínů drží hrany čitelné i ve stínu.
  var casti=[];
  function drahokam(r,x,y,z,naklon){
    function bod(i,k,h){var a=i*Math.PI/3,u=r*k*Math.cos(a),v=r*h;
      return [x+u*Math.cos(naklon)+v*Math.sin(naklon),y+r*k*Math.sin(a),z+v*Math.cos(naklon)-u*Math.sin(naklon)];}
    function plocha(a,b,c,barva){
      var g=new T.BufferGeometry();
      g.setAttribute('position',new T.Float32BufferAttribute(a.concat(b,c),3));
      casti.push([hranate(g),barva]);
    }
    for(var i=0;i<6;i++){
      var a=bod(i,1,0),b=bod(i+1,1,0),c=bod(i,.74,.94),d=bod(i+1,.74,.94);
      plocha(a,b,c,i%2?'#ff3866':'#de1257');
      plocha(c,b,d,i%2?'#ff7790':'#ff396e');
      plocha(c,d,bod(0,0,1.8),i%2?'#ffdace':'#ff91ae');
      plocha(b,a,bod(0,0,-1.24),i%2?'#990d54':'#e51958');
    }
  }
  drahokam(.265,0,0,.62,0);
  drahokam(.103,.307,.045,.49,.43);
  drahokam(.083,-.315,-.04,.74,-.35);
  return slep(casti);
}
function hvezda(){
  var s=new T.Shape();for(var i=0;i<10;i++){var a=i*Math.PI/5,r=i%2?.17:.4;s[i?'lineTo':'moveTo'](Math.sin(a)*r,Math.cos(a)*r);}
  var g=new T.ExtrudeGeometry(s,{depth:.12,bevelEnabled:true,bevelSize:.03,bevelThickness:.03,bevelSegments:1});g.translate(0,0,-.06);g.rotateX(Math.PI/2);
  return slep([[g,'#ffb723',0,0,.62],[g,'#fff09a',0,0,.62,0,0,0,[.72,1.18,.72]]]);
}
function vlocka(){                                       // ledový úkol, u kterého se neví druh
  var c=[],S=Math.sin,C=Math.cos;
  for(var i=0;i<6;i++){
    var a=i*Math.PI/3;c.push([kvadr(.085,.11,.4),'#38bdf8',S(a)*.2,0,.62+C(a)*.2,0,a,0]);
    [-.85,.85].forEach(function(o){c.push([kvadr(.065,.09,.17),'#7dd3fc',S(a)*.23+S(a+o)*.075,0,.62+C(a)*.23+C(a+o)*.075,0,a+o,0]);});
  }
  return slep(c);
}
function strom(druh){                                    // výška 1, měří se v metrech
  var kmen=[valec(.032,.054,.43,6),'#704537',0,0,.215];
  if(druh)return slep([kmen,[hranate(kuzel(.29,.44,8)),'#106255',0,0,.46],
    [hranate(kuzel(.232,.42,8)),'#179673',0,0,.64,0,0,.39],
    [hranate(kuzel(.158,.37,8)),'#65ce89',0,0,.827]]);
  function koruna(r){return new T.IcosahedronGeometry(r,0);}
  return slep([kmen,[koruna(.318),'#238665',0,0,.56],[koruna(.21),'#42b678',.13,.05,.694],
    [koruna(.204),'#58bf76',-.14,-.05,.68],[koruna(.204),'#92d965',-.03,.01,.81]]);
}
return {postavy:MODELY,tramvaj:tramvaj,krystal:krystal,hvezda:hvezda,vlocka:vlocka,strom:strom,valec:valec};
}};
