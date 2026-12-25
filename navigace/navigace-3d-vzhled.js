// VZHLED navigace: barvy mapy podle denní doby. Zbytek vzhledu je v navigace-3d.css; logika v navigace.html tenhle soubor nezná.
window.NAV_VZHLED={
/* Fáze dne: den, zlata (nízké slunce), noc. Klíče v "vrstvy" jsou jména vrstev mapového podkladu. */
faze:{
  den:{vrstvy:{background:'#eef1ed',water:'#86caf0',park:'#a3e1bf','landcover-wood':'#7bcaaa','landcover-grass':'#c4ead0','landcover-grass-park':'#a3e1bf',
    building:'#e0d5c8','landuse-school':'#f6e6c4','landuse-hospital':'#f8d9d9','landuse-cemetery':'#cfe3bd',
    'highway-path':'#bd8a6b','highway-minor':'#ffffff','highway-secondary-tertiary':'#ffe083','highway-primary':'#ffc65c','highway-trunk':'#ffb04a','highway-motorway':'#ff9a5a'},
    okrajCest:'#b2bfc9'},
  zlata:{vrstvy:{background:'#f8dfd3',water:'#769fc1',park:'#bbcd9d','landcover-wood':'#8eb097','landcover-grass':'#d9dbaa','landcover-grass-park':'#bbcd9d',
    building:'#e6c9ac','landuse-school':'#f5dcb0','landuse-hospital':'#f3cbbd','landuse-cemetery':'#d5d3a4',
    'highway-path':'#b87c5c','highway-minor':'#fff8ec','highway-secondary-tertiary':'#ffd27a','highway-primary':'#ffb457','highway-trunk':'#ff9f48','highway-motorway':'#ff8a50'},
    okrajCest:'#c08e8d'},
  noc:{tma:true,plocha:'#192442',cara:'#405276',text:'#c5d0dc',obrysTextu:'#121832',
    vrstvy:{background:'#121832',water:'#12466b',park:'#103e42','landcover-wood':'#103339','landcover-grass':'#154447','landcover-grass-park':'#103e42',
    building:'#222d3b','highway-path':'#7d6a5c','highway-minor':'#405276','highway-secondary-tertiary':'#6b6038','highway-primary':'#7d6632','highway-trunk':'#86652f','highway-motorway':'#8d5a30'},
    okrajCest:'#0f151d'}
}};
