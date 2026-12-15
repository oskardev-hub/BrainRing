'use strict';
// Executes the current page's real shortcut guard/listener, not a copied model.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict');
const html=fs.readFileSync(path.resolve(__dirname,'../../web/operator/console.html'),'utf8');
const from=html.indexOf('function gameShortcutAllowed(e){'),until=html.indexOf("$('undo').onclick",from);
assert.ok(from>=0&&until>from);
let listener,modal=false,commands=[],prevented=false;
const button={_a:{op:'a_start',k:'Пробіл'},disabled:false};
const state={available:true,arena:{},check:false,undo:true};
const env={state,busy:false,document:{querySelector:()=>modal?{}:null,addEventListener:(type,fn)=>{assert.equal(type,'keydown');listener=fn;}},
 $:id=>({querySelectorAll:()=>[button]}),ripple:()=>{},arenaAct:a=>commands.push(a.op),act:op=>commands.push(op),
 plan:()=>['open','correct','wrong'],ACTIONS:{open:{k:'Пробіл'},correct:{k:'Enter'},wrong:{k:'⌫'}}};
vm.createContext(env);vm.runInContext(html.slice(from,until),env);
function key(overrides={}){
 commands=[];prevented=false;
 listener(Object.assign({key:' ',code:'Space',target:{closest:()=>null},preventDefault(){prevented=true;}},overrides));
 return commands.slice();
}
assert.deepEqual(key(),['a_start']);assert.ok(prevented);
for(const name of ['pairVeil','askVeil','stageVeil','native dialog']){
 modal=true;assert.deepEqual(key(),[],name+' cannot start the game');modal=false;
}
for(const name of ['INPUT','SELECT','TEXTAREA','contenteditable','nested span in button','combobox','label','link'])
 assert.deepEqual(key({target:{closest:()=>({name})}}),[],name+' owns its keys');
assert.deepEqual(key({target:{isContentEditable:true}}),[]);
assert.deepEqual(key({composedPath:()=>[{closest:()=>({tagName:'SELECT'})},{closest:()=>null}]}),[],'shadow DOM editable path');
for(const property of ['defaultPrevented','repeat','isComposing','altKey'])assert.deepEqual(key({[property]:true}),[],property);
assert.deepEqual(key({key:'Enter',code:'Enter',ctrlKey:true}),[],'Ctrl+Enter is not a verdict');
assert.deepEqual(key({key:'z',code:'KeyZ',ctrlKey:true}),['undo']);
assert.deepEqual(key({key:'z',code:'KeyZ',metaKey:true}),['undo']);
env.busy=true;assert.deepEqual(key(),[]);env.busy=false;
state.available=false;assert.deepEqual(key(),[]);state.available=true;
state.arena=null;env.$=id=>({querySelector:()=>({disabled:false})});
assert.deepEqual(key(),['open']);assert.deepEqual(key({key:'Enter',code:'Enter'}),['correct']);
assert.deepEqual(key({key:'Backspace',code:'Backspace'}),['wrong']);
modal=true;assert.deepEqual(key({key:'Enter',code:'Enter'}),[],'a dialog cannot judge a classic answer');
console.log('PASS production keyboard listener: all modals, editable/interactive focus, composition, modifiers, unavailable/busy state and intended game shortcuts');
