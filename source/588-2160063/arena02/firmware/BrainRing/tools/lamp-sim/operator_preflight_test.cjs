'use strict';
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict');
const html=fs.readFileSync(path.resolve(__dirname,'../../web/operator/console.html'),'utf8');
const from=html.indexOf('const ARENA_MAX_TEAMS='),until=html.indexOf('\nasync function act(',from);
assert.ok(from>=0&&until>from);const env={};vm.createContext(env);vm.runInContext(html.slice(from,until),env);
const state=count=>({teams:Array.from({length:count},()=>({active:true})),arena:{cats:[{kind:'standard',block:1,cells:[1,2,3,4]}],rules:{auctionRound:10,perRound:4,breakAfter:5}}});
for(const count of [0,1,13,32])assert.ok(env.arenaRosterProblem(state(count),false),'unsafe roster '+count);
for(const count of [2,4,8,12])assert.equal(env.arenaRosterProblem(state(count),true),'');
let s=state(4);s.teams.forEach((t,i)=>t.active=i===0);assert.ok(env.arenaRosterProblem(s,true));assert.equal(env.arenaRosterProblem(s,false),'');
for(const error of ['roster','active','auction-count','round-layout','block-layout']){s=state(4);s.arena.startError=error;assert.ok(env.arenaRosterProblem(s,true),error);}
for(const score of [10200,163200,1408000])assert.equal(env.stakeProblem(score,score,50),'','full-score all-in '+score);
assert.equal(env.stakeProblem(12345,12345,50),'','all-in is allowed off the regular step');
for(const value of [-1,1.5,NaN,Infinity,163201])assert.ok(env.stakeProblem(163200,value,50));
assert.ok(env.stakeProblem(163200,125,50),'regular stake step');
assert.ok(env.stakeProblem(2147483647,1,1),'winning cannot overflow signed score');
assert.equal(env.stakeProblem(-100,0,50),'','negative score allows zero stake');
console.log('PASS production preflight: 2–12 roster, active players, server start errors, full-score all-in, step and overflow validation');
