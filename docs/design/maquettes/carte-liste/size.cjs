const fs=require('fs'),z=require('zlib')
const br=s=>z.brotliCompressSync(Buffer.from(s)).length
const css=fs.readdirSync('.').filter(f=>f.endsWith('.css'))
// extract top-level rules mentioning a selector (minified css: split on '}' carefully incl. @container/@media blocks)
function rules(src,re){let out='',depth=0,start=0,buf=[];for(let i=0;i<src.length;i++){const c=src[i];if(c==='{')depth++;else if(c==='}'){depth--;if(depth===0){const r=src.slice(start,i+1);if(re.test(r))out+=r;start=i+1}}}return out}
for (const [label,re] of [['nouvelle carte (list-card, list-product-grid)',/\.list-card|\.list-product-grid/],['ProductCard (.product-card)',/\.product-card[_-]|\.product-card[{,.:\s\[]/],['CategoryProductListView (.category-product-list)',/\.category-product-list/],['CategoryProductCardGrid (.category-product-card)',/\.category-product-card/]]){
  let tot='';const where=[]
  for(const f of css){const r=rules(fs.readFileSync(f,'utf8'),re);if(r.length){tot+=r;where.push(f+':'+r.length)}}
  console.log(label,'brut',tot.length,'brotli',br(tot),where.join(' '))
}
const js=fs.readdirSync('.').filter(f=>f.endsWith('.js'))
for (const [label,needle] of [['ListProductCard','list-card__overlay-link'],['ListProductGrid','list-product-grid__cell'],['ProductCard','product-card__overlay-link'],['CategoryProductListView','category-product-list__overlay-link'],['CategoryProductCardGrid','category-product-card-col'],['useListCardPrototype','nudger-proto-carte']]){
  const fsn=js.filter(f=>fs.readFileSync(f,'utf8').includes(needle))
  console.log(label, fsn.map(f=>{const s=fs.readFileSync(f,'utf8');return f+' '+s.length+'/'+br(s)}).join(' | '))
}
