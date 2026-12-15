// Build-time only. Versions are fixed by the existing package-lock.json.
// No property or top-level mangling: pages share explicit browser globals.
const fs = require('node:fs');
const terser = require('terser');
const html = require('html-minifier-terser');
const CleanCSS = require('clean-css');
const jsOptions = {ecma:2020,compress:{passes:2},mangle:true,format:{comments:false}};
(async () => {
  const source=fs.readFileSync(0,'utf8'),extension=process.argv[2];
  let output=source;
  if(extension==='.js')output=(await terser.minify(source,jsOptions)).code;
  else if(extension==='.css'){
    const result=new CleanCSS({level:1}).minify(source);
    if(result.errors.length)throw Error(result.errors.join('\n'));output=result.styles;
  }else if(extension==='.html')output=await html.minify(source,{
    removeComments:true,collapseWhitespace:true,conservativeCollapse:true,
    minifyCSS:{level:1},minifyJS:jsOptions,removeOptionalTags:false,
    removeAttributeQuotes:false,sortAttributes:false,sortClassName:false
  });
  else if(extension==='.json')output=JSON.stringify(JSON.parse(source));
  process.stdout.write(output);
})().catch(error=>{process.stderr.write(error.stack+'\n');process.exit(1);});
