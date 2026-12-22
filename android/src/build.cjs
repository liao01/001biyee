const fs = require('node:fs')
const path = require('node:path')
const dep = require('node:module').createRequire(path.resolve(__dirname,'../../web/package.json'))
const root = path.resolve(__dirname,'../../miniprogram')
const out = path.resolve(__dirname,'../app/build/mobile')
const {pages} = require(root+'/app.json')
const read = p => fs.readFileSync(root+'/'+p,'utf8')
fs.mkdirSync(out,{recursive:true})
const write = (name,text) => fs.writeFileSync(out+'/'+name,text)
for(const file of ['index.html','runtime.js']) fs.copyFileSync(__dirname+'/'+file,out+'/'+file)
fs.cpSync(root+'/assets',out+'/assets',{recursive:true})
fs.copyFileSync(dep.resolve('vue/dist/vue.runtime.global.prod.js'),out+'/vue.js')
fs.copyFileSync(path.join(path.dirname(dep.resolve('vue/package.json')),'LICENSE'),out+'/vue-license.txt')
const publicBase=require(root+'/config').baseUrl
write('server.txt',publicBase)
const secureBase=publicBase.replace(/^http:/,'https:')

// Only compile repository templates. Server text is passed as Vue text nodes.
const parse = file => dep('@vue/compiler-dom').baseParse(read(file+'.wxml'),{
  parseMode:'base',delimiters:['[[[',']]]']
}).children
const json = JSON.stringify
function expression(s) {
  const parts=s.split(/\{\{([\s\S]*?)\}\}/g)
  return parts.map((v,i)=>i%2?'('+v+')':v?json(v):'').filter(Boolean).join('+') || '""'
}
function attributes(n){
  return Object.fromEntries((n.props||[]).map(a=>[a.name,a.value?.content??'']))
}
function render(nodes){
  const list=[]
  let chain=false
  for(const node of nodes){
    if(node.type===3 || node.tag==='import' || node.type===2&&!node.content.trim())continue
    const a=attributes(node)
    const props=Object.entries(a).filter(([k])=>!k.startsWith('wx:')).map(([k,v])=>json(k)+':'+expression(v))
    let value=node.type===2?expression(node.content):
      node.tag==='template'?'T('+json(a.is)+',{'+a.data.slice(2,-2)+'})':
      node.tag==='block'?render(node.children):
      'H('+json(node.tag)+',{'+props.join(',')+'},'+render(node.children)+')'
    if('wx:if' in a || 'wx:elif' in a)value=expression(a['wx:if']||a['wx:elif'])+'?'+value+':null'
    if(a['wx:for'])value='('+expression(a['wx:for'])+'||[]).map(('+ (a['wx:for-item']||'item')+','+(a['wx:for-index']||'index')+')=>'+value+')'
    if('wx:elif' in a || 'wx:else' in a){
      if(!chain)throw Error('Missing wx:if')
      list.push(list.pop().slice(0,-4)+value)
    }else list.push(value)
    chain='wx:if' in a || 'wx:elif' in a
  }
  return '['+list.join(',')+']'
}
const views=parse('templates').filter(n=>n.tag==='template').map(n=>[attributes(n).name,n.children])
const entry='require("./config").secureBaseUrl='+json(secureBase)+';globalThis.sessionVisible=require("./lib/http").visibility;let last; globalThis.Page=p=>last=p; globalThis.screens={};\n'+pages.map(p=>
  'require("./'+p+'.js");screens["'+p+'"]={...last,...'+read(p+'.json')+'};').join('\n')
const bundle=dep('esbuild').buildSync({absWorkingDir:path.resolve(__dirname,'..'),stdin:{contents:entry,resolveDir:root},bundle:true,write:false,target:'chrome80'}).outputFiles[0].text
write('pages.js',bundle+'\nwindow.views={'+views.concat(pages.map(p=>[p,parse(p)])).map(([name,n])=>
  json(name)+':function(scope,H,T){with(scope){return '+render(n)+'}}').join(',\n')+'}')
function style(file,prefix=''){
  const ast=dep('postcss').parse(read(file+'.wxss'))
  ast.walkRules(rule=>{rule.selectors=rule.selectors.map(s=>prefix+s.replace(/(^|[\s>])(page|view|image|text)(?=$|[\s.>:#])/g,
    (_,before,tag)=>before+({page:'body',view:'div',image:'img',text:'span'})[tag]))})
  return ast.toString().replace(/([\d.]+)rpx/g,(_,n)=>Number(n)/7.5+'vw')
}
write('app.css',[style('app'),...pages.map(p=>style(p,'#app.'+p.split('/')[1]+' ')),fs.readFileSync(__dirname+'/base.css','utf8')].join('\n'))

