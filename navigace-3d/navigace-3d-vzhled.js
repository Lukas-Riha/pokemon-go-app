// VZHLED 3D navigace: barvy mapy a všechny 3D modely. Upravuje se tady a v navigace-3d.css;
// logika navigace je v navigace-3d.html a tenhle soubor ji nezná.
// Modely: jednotka = výška postavy, z = nahoru, postavy koukají na +y (sever), stojí na z = 0.
window.NAV_VZHLED={
/* Fáze dne: den, zlata (nízké slunce), noc. Klíče v "vrstvy" jsou jména vrstev mapového podkladu. */
faze:{
  den:{vrstvy:{background:'#f1ece3',water:'#86caf0',park:'#b5e298','landcover-wood':'#9bd184','landcover-grass':'#c4e8a4','landcover-grass-park':'#b5e298',
    building:'#e0d5c8','landuse-school':'#f6e6c4','landuse-hospital':'#f8d9d9','landuse-cemetery':'#cfe3bd',
    'highway-path':'#bd8a6b','highway-minor':'#ffffff','highway-secondary-tertiary':'#ffe083','highway-primary':'#ffc65c','highway-trunk':'#ffb04a','highway-motorway':'#ff9a5a'},
    okrajCest:'#cbbba8',domy:'#e9ddcf',obloha:['#a9d6f5','#eaf3f8','#f1ece3'],svetlo:['#ffffff',.35],obloha3d:['#ffffff','#b9a892',2.1],slunce3d:['#fff6e4',1.9]},
  zlata:{vrstvy:{background:'#f7e4cd',water:'#8fb6d8',park:'#c3d08a','landcover-wood':'#a9c07a','landcover-grass':'#d3d99a','landcover-grass-park':'#c3d08a',
    building:'#e6c9ac','landuse-school':'#f5dcb0','landuse-hospital':'#f3cbbd','landuse-cemetery':'#d5d3a4',
    'highway-path':'#b87c5c','highway-minor':'#fff8ec','highway-secondary-tertiary':'#ffd27a','highway-primary':'#ffb457','highway-trunk':'#ff9f48','highway-motorway':'#ff8a50'},
    okrajCest:'#cfa98a',domy:'#f3cda9',obloha:['#f6a878','#ffd9b0','#f7e4cd'],svetlo:['#ffd2a1',.5],obloha3d:['#ffe3c4','#a9846b',1.8],slunce3d:['#ffb066',2.5]},
  noc:{tma:true,plocha:'#1a232f',cara:'#3a4758',text:'#c5d0dc',obrysTextu:'#141b25',
    vrstvy:{background:'#141b25',water:'#173f5f',park:'#183526','landcover-wood':'#173322','landcover-grass':'#1a3828','landcover-grass-park':'#183526',
    building:'#222d3b','highway-path':'#7d6a5c','highway-minor':'#3a4758','highway-secondary-tertiary':'#6b6038','highway-primary':'#7d6632','highway-trunk':'#86652f','highway-motorway':'#8d5a30'},
    okrajCest:'#0f151d',domy:'#2c3a4e',okna:{zed:'#2c3a4e',tmave:'#1d2836',sviti:['#ffd97a','#ffc257','#fff0b8'],kolik:.3},
    obloha:['#0b1119','#1c2836','#141b25'],svetlo:['#9db8e0',.25],obloha3d:['#b9ccf0','#2a3446',1.5],slunce3d:['#cfdcff',1.1]}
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
function koule(r){return new T.SphereGeometry(r,14,10);}
function valec(a,b,v,n){var g=new T.CylinderGeometry(a,b,v,n||18);g.rotateX(Math.PI/2);return g;}   // stojí na výšku
function kapsle(r,v){var g=new T.CapsuleGeometry(r,v,4,10);g.rotateX(Math.PI/2);return g;}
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
    var kuze='#f0c19c',bunda='#e8504f',kalhoty='#2b3d5b';
    function noha(x,s){return {x:x,z:.36,smer:s,casti:[[kapsle(.062,.2),kalhoty,0,0,-.15],[kvadr(.12,.2,.08),'#f4f7fa',0,.03,-.32]]};}
    function ruka(x,s){return {x:x,z:.62,smer:s,casti:[[kapsle(.048,.17),bunda,0,0,-.11],[koule(.052),kuze,0,0,-.24]]};}
    return model([[kapsle(.145,.17),bunda,0,0,.5],[new T.TorusGeometry(.1,.035,8,16),'#ffd34d',0,0,.68],[koule(.165),kuze,0,.01,.83],
      [new T.SphereGeometry(.178,16,8,0,6.3,0,1.45),'#2f7de1',0,0,.85,Math.PI/2],[koule(.05),'#ffffff',0,0,1.05],
      [koule(.02),'#222222',-.06,.16,.84],[koule(.02),'#222222',.06,.16,.84],
      [kvadr(.25,.13,.3),'#159a8c',0,-.18,.54],[kvadr(.18,.05,.13),'#0e776c',0,-.265,.48],[valec(.05,.05,.27),'#f6b73c',0,-.19,.72,0,Math.PI/2]],
      [noha(-.075,1),noha(.075,-1),ruka(-.2,-1),ruka(.2,1)]);
  },
  liska:function(){
    var o='#ee7b30',b='#fff4e6',t='#4a2f27';
    function noha(x,s){return {x:x,z:.28,smer:s,casti:[[kapsle(.055,.14),o,0,0,-.11],[koule(.065),t,0,.02,-.22]]};}
    function ruka(x,s){return {x:x,z:.52,smer:s,casti:[[kapsle(.042,.12),o,0,0,-.09],[koule(.05),t,0,0,-.18]]};}
    return model([[kapsle(.14,.14),o,0,0,.43],[koule(.12),b,0,.055,.42],[koule(.185),o,0,0,.74,0,0,0,[1.1,1,.92]],[koule(.1),b,0,.12,.69],
      [kuzel(.06,.13),b,0,.21,.7,-Math.PI/2],[koule(.026),t,0,.28,.7],[koule(.022),t,-.08,.165,.78],[koule(.022),t,.08,.165,.78],
      [kuzel(.075,.2,4),o,-.11,0,.96],[kuzel(.075,.2,4),o,.11,0,.96],[kuzel(.035,.08,4),t,-.11,0,1.04],[kuzel(.035,.08,4),t,.11,0,1.04],
      [new T.TorusGeometry(.115,.032,8,16),'#2f7de1',0,0,.59]],
      [noha(-.075,1),noha(.075,-1),ruka(-.17,-1),ruka(.17,1),
       {x:0,y:-.12,z:.32,smer:.5,osa:'z',casti:[[koule(.1),o,0,-.12,.06,.7,0,0,[.8,1.7,.8]],[koule(.085),b,0,-.29,.18,.7,0,0,[.8,1.3,.8]]]}]);
  },
  robot:function(){
    var s='#dfe7ef',m='#4f6d8f',z='#38e08a';
    function noha(x,q){return {x:x,z:.3,smer:q,casti:[[valec(.04,.04,.2),m,0,0,-.1],[kvadr(.13,.2,.08),s,0,.03,-.25]]};}
    function ruka(x,q){return {x:x,z:.58,smer:q,casti:[[valec(.035,.035,.2),m,0,0,-.1],[koule(.06),s,0,0,-.22]]};}
    return model([[kvadr(.34,.24,.32),s,0,0,.47],[kvadr(.2,.02,.14),z,0,.125,.49],[valec(.05,.05,.08),m,0,0,.66],[kvadr(.36,.28,.26),s,0,0,.82],
      [kvadr(.28,.02,.15),'#16202c',0,.145,.83],[koule(.028),z,-.07,.155,.84],[koule(.028),z,.07,.155,.84],[valec(.012,.012,.14),m,0,0,1.01],[koule(.04),'#ff5470',0,0,1.1],
      [kvadr(.24,.1,.24),m,0,-.17,.48],[valec(.045,.06,.12),'#f6b73c',-.06,-.18,.33],[valec(.045,.06,.12),'#f6b73c',.06,-.18,.33]],
      [noha(-.09,1),noha(.09,-1),ruka(-.23,-1),ruka(.23,1)]);
  },
  auto:function(){
    var c=[[kvadr(.56,1.1,.22),'#e8504f',0,0,.24],[kvadr(.5,.58,.2),'#2a3b50',0,-.06,.44],[kvadr(.47,.5,.05),'#e8504f',0,-.06,.555],
      [kvadr(.12,.03,.07),'#fff3b0',-.18,.55,.27],[kvadr(.12,.03,.07),'#fff3b0',.18,.55,.27],[kvadr(.12,.03,.07),'#ff2d3f',-.18,-.55,.28],[kvadr(.12,.03,.07),'#ff2d3f',.18,-.55,.28],[kvadr(.2,.03,.08),'#ffffff',0,-.55,.2]];
    [[-.27,.34],[.27,.34],[-.27,-.34],[.27,-.34]].forEach(function(k){c.push([valec(.13,.13,.1),'#1b1f25',k[0],k[1],.13,0,Math.PI/2],[valec(.06,.06,.11),'#c5ced8',k[0],k[1],.13,0,Math.PI/2]);});
    return model(c,[]);
  }
};
function tramvaj(){
  var c=[[kvadr(1.25,.4,.42),'#d92f36',0,0,.36],[kvadr(1.26,.41,.15),'#f7efe0',0,0,.46],[kvadr(1.2,.36,.07),'#f7efe0',0,0,.6],[valec(.012,.012,.2),'#333333',0,0,.72],[kvadr(.3,.02,.02),'#333333',0,0,.82]];
  [-.45,-.15,.15,.45].forEach(function(x){c.push([kvadr(.2,.43,.13),'#24374c',x,0,.46]);});
  [-.38,.38].forEach(function(x){c.push([kvadr(.3,.3,.14),'#22262c',x,0,.1]);});
  return slep(c);
}
function krystal(){                                     // vlastní tvar: šestiboký krystal s úlomky
  function sutr(r,h){var a=kuzel(r,h*.62,6),b=kuzel(r,h*.38,6);b.rotateX(Math.PI);a.translate(0,0,h*.31);b.translate(0,0,-h*.19);return [hranate(a),hranate(b)];}
  var v=sutr(.25,.86),u=sutr(.09,.32);
  return slep([[v[0],'#ff3d63',0,0,.6],[v[1],'#a3123a',0,0,.6],[u[0],'#ff7d95',.3,.05,.42,.3,.4],[u[1],'#c4204b',.3,.05,.42,.3,.4],[u[0],'#ff7d95',-.27,-.12,.68,-.3,-.35],[u[1],'#c4204b',-.27,-.12,.68,-.3,-.35]]);
}
function hvezda(){
  var s=new T.Shape();for(var i=0;i<10;i++){var a=i*Math.PI/5,r=i%2?.17:.4;s[i?'lineTo':'moveTo'](Math.sin(a)*r,Math.cos(a)*r);}
  var g=new T.ExtrudeGeometry(s,{depth:.12,bevelEnabled:true,bevelSize:.03,bevelThickness:.03,bevelSegments:1});g.translate(0,0,-.06);g.rotateX(Math.PI/2);
  return slep([[g,'#ffc928',0,0,.62]]);
}
function strom(druh){                                    // výška 1, měří se v metrech
  if(druh)return slep([[valec(.03,.045,.3,6),'#7a5236',0,0,.15],[kuzel(.27,.5,7),'#3f8f4a',0,0,.48],[kuzel(.2,.42,7),'#56a85a',0,0,.76]]);
  function koruna(r){return hranate(new T.IcosahedronGeometry(r,1));}
  return slep([[valec(.035,.05,.4,6),'#84593b',0,0,.2],[koruna(.27),'#4f9f4c',0,0,.6],[koruna(.19),'#68b858',.13,.05,.77],[koruna(.16),'#5bab50',-.14,-.05,.72]]);
}
return {postavy:MODELY,tramvaj:tramvaj,krystal:krystal,hvezda:hvezda,strom:strom,valec:valec};
}};
