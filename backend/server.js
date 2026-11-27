import express from "express";
import cors from "cors";
import dotenv from "dotenv";
import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { v4 as uuid } from "uuid";
import nodemailer from "nodemailer";
import { chromium } from "playwright";

dotenv.config();
const app = express();
app.use(cors());
app.use(express.json({limit:"3mb"}));
const DATA = path.resolve(process.env.NASPO_DATA_DIR || "./data");
const JOBS = path.join(DATA, "jobs");
const PROJECTS = path.join(DATA, "projects");
await fs.mkdir(JOBS,{recursive:true}); await fs.mkdir(PROJECTS,{recursive:true});

const AGENTS = {
 Nova:"You are Nova, coordinator. Convert the user's exact original request into a plan, explicit acceptance criteria, constraints, and deliverables. Never silently drop requirements.",
 Oracle:"You are Oracle, technical researcher. Recommend reliable implementation choices, identify risks and dependencies. Do not invent research or claim browsing if unavailable.",
 Atlas:"You are Atlas, senior software builder. Return a complete runnable project as JSON with projectName and files [{path,content}]. Include every acceptance criterion. No placeholders for core features.",
 Sentinel:"You are Sentinel, independent requirements monitor. Compare files against original request and acceptance criteria. List missing, partial, risky, and verified items. Be strict.",
 Pixel:"You are Pixel, QA tester. Run available real checks. Separate EXECUTED PASS/FAIL from STATIC REVIEW and NOT TESTED. Never claim a button was clicked or game launched unless it happened."
};

function auth(req,res,next){
 const expected=process.env.NASPO_DEVICE_TOKEN;
 if(process.env.NODE_ENV==="production" && !expected) return res.status(503).json({error:"Server device token is not configured"});
 if(expected && req.headers.authorization !== `Bearer ${expected}`) return res.status(401).json({error:"Unauthorized"});
 next();
}
async function saveJob(job){ await fs.writeFile(path.join(JOBS,`${job.id}.json`),JSON.stringify(job,null,2)); }
async function callModel(system,user,mode="AUTO",offlineUrl=""){
 const useOffline = mode==="OFFLINE" || (mode==="AUTO" && !process.env.AI_API_KEY);
 const base = useOffline ? (offlineUrl || process.env.NASPO_LOCAL_AI_URL) : process.env.AI_BASE_URL || "https://api.openai.com/v1";
 const key = useOffline ? (process.env.NASPO_LOCAL_AI_KEY || "local") : process.env.AI_API_KEY;
 if(!base) return {text:"",available:false,provider:"none",error:"No AI endpoint configured"};
 if(!useOffline && !process.env.AI_API_KEY) return {text:"",available:false,provider:"none",error:"Online AI key is not configured"};
 try{
  const r=await fetch(`${base.replace(/\/$/,"")}/chat/completions`,{
   method:"POST",headers:{"Content-Type":"application/json","Authorization":`Bearer ${key}`},
   body:JSON.stringify({model:useOffline?"local-model":process.env.AI_MODEL||"gpt-4.1-mini",
    messages:[{role:"system",content:system},{role:"user",content:user}],temperature:0.2})
  });
  if(!r.ok) throw new Error(`AI endpoint HTTP ${r.status}: ${(await r.text()).slice(0,300)}`);
  const data=await r.json();
  return {text:data.choices?.[0]?.message?.content||"",available:true,provider:useOffline?"offline":"online"};
 }catch(e){return {text:"",available:false,provider:useOffline?"offline":"online",error:e.message};}
}
function parseJson(text){
 const cleaned=text.replace(/^```(?:json)?/i,"").replace(/```$/,"").trim();
 const start=cleaned.indexOf("{"), end=cleaned.lastIndexOf("}");
 if(start<0||end<start) throw new Error("Agent did not return JSON");
 return JSON.parse(cleaned.slice(start,end+1));
}
async function agent(name, prompt, mode, offlineUrl){
 return callModel(AGENTS[name],prompt,mode,offlineUrl);
}
function validateFiles(files){
 if(!Array.isArray(files)||files.length===0) throw new Error("Builder returned no files");
 return files.map(f=>{
  const p=String(f.path||"");
  if(!p || p.startsWith("/") || p.includes("\\") || p.split("/").some(x=>!x||x===".."||x===".")) throw new Error(`Unsafe path: ${p}`);
  const content=String(f.content??"");
  if(Buffer.byteLength(content,"utf8")>1_000_000) throw new Error(`File too large: ${p}`);
  return {path:p,content};
 });
}
async function runWebTests(files, workDir){
 const results=[];
 const html=files.some(f=>f.path.endsWith(".html"));
 if(!html) return {status:"NOT TESTED",reason:"No HTML entry point detected; native/game runtime test requires a configured device/emulator runner.",checks:[]};
 for(const f of files){
  const dest=path.join(workDir,f.path); await fs.mkdir(path.dirname(dest),{recursive:true}); await fs.writeFile(dest,f.content);
 }
 const index=files.find(f=>/(^|\/)index\.html$/i.test(f.path)) || files.find(f=>f.path.endsWith(".html"));
 const browser=await chromium.launch({headless:true});
 try{
  const page=await browser.newPage();
  const errors=[]; page.on("pageerror",e=>errors.push(e.message)); page.on("console",m=>{if(m.type()==="error") errors.push(m.text());});
  await page.goto("file://"+path.join(workDir,index.path),{waitUntil:"domcontentloaded",timeout:20000});
  const title=await page.title();
  results.push({name:"Launch HTML entry point",status:"PASS",detail:`Loaded ${index.path}; title="${title}"`});
  const buttons=await page.locator("button, [role=button], input[type=button], input[type=submit]").count();
  results.push({name:"Discover clickable controls",status:"PASS",detail:`Found ${buttons} controls`});
  const count=Math.min(buttons,30);
  for(let i=0;i<count;i++){
   const control=page.locator("button, [role=button], input[type=button], input[type=submit]").nth(i);
   try{await control.click({timeout:1500}); results.push({name:`Click control ${i+1}`,status:"PASS",detail:"Click dispatched successfully"});}
   catch(e){results.push({name:`Click control ${i+1}`,status:"FAIL",detail:e.message.slice(0,180)});}
  }
  await page.screenshot({path:path.join(workDir,"pixel-screenshot.png"),fullPage:true}).catch(()=>{});
  if(errors.length) results.push({name:"Browser console/page errors",status:"FAIL",detail:errors.slice(0,8).join(" | ")});
  else results.push({name:"Browser console/page errors",status:"PASS",detail:"No page errors or console errors observed"});
  return {status:results.some(x=>x.status==="FAIL")?"FAIL":"PASS",checks:results,screenshot:"pixel-screenshot.png"};
 } finally {await browser.close();}
}
async function sendEmail(subject,body){
 if(!process.env.SMTP_HOST||!process.env.REPORT_EMAIL) return {sent:false,reason:"SMTP or REPORT_EMAIL not configured"};
 const transporter=nodemailer.createTransport({host:process.env.SMTP_HOST,port:Number(process.env.SMTP_PORT||587),secure:false,auth:{user:process.env.SMTP_USER,pass:process.env.SMTP_PASS}});
 await transporter.sendMail({from:process.env.SMTP_FROM,to:process.env.REPORT_EMAIL,subject,text:body});
 return {sent:true};
}
async function executeTask(prompt,mode,offlineUrl){
 const id=uuid(), job={id,prompt,mode,status:"running",createdAt:new Date().toISOString(),agents:{},events:[]};
 await saveJob(job);
 const log=(message)=>job.events.push({at:new Date().toISOString(),message});
 try{
  log("Nova: planning and acceptance criteria");
  const nova=await agent("Nova",prompt,mode,offlineUrl); job.agents.nova=nova;
  if(!nova.available) throw new Error(`AI unavailable (${nova.provider}): ${nova.error}. Configure an AI endpoint; local fallback does not generate full projects.`);
  log("Oracle: technical research and risks");
  job.agents.oracle=await agent("Oracle",`Original request:\n${prompt}\n\nNova plan:\n${nova.text}\n\nGive concise implementation recommendations and risks.`,mode,offlineUrl);
  log("Atlas: generating project");
  const atlas=await agent("Atlas",`Return ONLY valid JSON: {"projectName":"...","files":[{"path":"...","content":"..."}]}\n\nOriginal user request:\n${prompt}\n\nNova acceptance criteria:\n${nova.text}\n\nOracle recommendations:\n${job.agents.oracle.text}\n\nBuild a complete project, not a mockup. Include a README and useful tests.`,mode,offlineUrl);
  let built=parseJson(atlas.text); built.files=validateFiles(built.files);
  log("Sentinel: independent requirements review");
  let review=await agent("Sentinel",`Return JSON {"blockingIssues":[],"warnings":[],"approved":true|false,"summary":"..."}.\nOriginal request:\n${prompt}\nAcceptance criteria:\n${nova.text}\nFiles:\n${built.files.map(f=>`FILE ${f.path}\n${f.content.slice(0,12000)}`).join("\n\n")}`,mode,offlineUrl);
  job.agents.sentinelFirst=review;
  let reviewObj={blockingIssues:["Sentinel review unavailable"],warnings:[],approved:false,summary:review.error||"Review unavailable"};
  try{if(review.available) reviewObj=parseJson(review.text);}catch{}
  if(!reviewObj.approved || reviewObj.blockingIssues?.length){
   log("Atlas: repair pass requested by Sentinel");
   const repair=await agent("Atlas",`Repair this project. Return ONLY JSON {"projectName":"...","files":[{"path":"...","content":"..."}]}.\nOriginal request:\n${prompt}\nAcceptance criteria:\n${nova.text}\nSentinel issues:\n${JSON.stringify(reviewObj)}\nCurrent files:\n${JSON.stringify(built.files)}`,mode,offlineUrl);
   if(repair.available){const repaired=parseJson(repair.text); built={...repaired,files:validateFiles(repaired.files)};}
   log("Sentinel: final review");
   review=await agent("Sentinel",`Return JSON {"blockingIssues":[],"warnings":[],"approved":true|false,"summary":"..."}.\nOriginal request:\n${prompt}\nCriteria:\n${nova.text}\nFiles:\n${built.files.map(f=>`FILE ${f.path}\n${f.content.slice(0,10000)}`).join("\n\n")}`,mode,offlineUrl);
  }
  job.agents.sentinelFinal=review;
  let finalReview={blockingIssues:["Final review unavailable"],warnings:[],approved:false,summary:review.error||"Review unavailable"};
  try{if(review.available) finalReview=parseJson(review.text);}catch{}
  log("Pixel: running available project tests");
  const temp=path.join(DATA,"pixel",id); await fs.mkdir(temp,{recursive:true});
  const webTests=await runWebTests(built.files,temp);
  const pixel=await agent("Pixel",`Original request:\n${prompt}\nAcceptance criteria:\n${nova.text}\nSentinel review:\n${JSON.stringify(finalReview)}\nExecuted test results:\n${JSON.stringify(webTests)}\nFiles:\n${built.files.map(f=>`${f.path}\n${f.content.slice(0,5000)}`).join("\n\n")}\n\nReturn JSON {"summary":"...","executed":[...],"staticReview":[...],"notTested":[...],"status":"PASS|FAIL|PARTIAL"}. Do not claim tests beyond the supplied executed results.`,mode,offlineUrl);
  job.agents.pixel=pixel;
  const report=`# NASPO Project Report\n\nTask ID: ${id}\n\n## Original request\n${prompt}\n\n## Nova plan / acceptance criteria\n${nova.text}\n\n## Oracle research\n${job.agents.oracle?.text||"Unavailable"}\n\n## Sentinel final review\n${review.text||review.error||"Unavailable"}\n\n## Pixel executed browser checks\n${JSON.stringify(webTests,null,2)}\n\n## Pixel QA analysis\n${pixel.text||pixel.error||"Unavailable"}\n\n## Important test boundary\nOnly tests listed under executed browser checks were run by this backend. Native Android/gameplay interaction is NOT TESTED unless an emulator/device runner is configured. Static code review is not a runtime test.\n`;
  built.files.push({path:"NASPO_REPORT.md",content:report});
  const projectId=uuid(), projectDir=path.join(PROJECTS,projectId); await fs.mkdir(projectDir,{recursive:true});
  for(const f of built.files){const dest=path.join(projectDir,f.path);await fs.mkdir(path.dirname(dest),{recursive:true});await fs.writeFile(dest,f.content);}
  job.status="completed";job.projectId=projectId;job.projectName=built.projectName||"NASPO Project";job.files=built.files;job.finishedAt=new Date().toISOString();job.review=finalReview;job.pixel=webTests;
  await saveJob(job);
  const mail=await sendEmail(`NASPO report: ${job.projectName}`,report).catch(e=>({sent:false,reason:e.message}));
  job.email=mail; await saveJob(job);
  return {id,projectId,projectName:job.projectName,files:built.files,report,email:mail,review:finalReview,pixel:webTests};
 }catch(e){job.status="failed";job.error=e.message;job.finishedAt=new Date().toISOString();await saveJob(job);throw e;}
}

app.get("/health",(_req,res)=>res.json({ok:true,service:"NASPO",version:"1.0.0",onlineAI:!!process.env.AI_API_KEY,offlineEndpoint:!!process.env.NASPO_LOCAL_AI_URL}));
app.post("/api/tasks",auth,async(req,res)=>{
 const prompt=String(req.body?.prompt||"").trim();
 if(!prompt) return res.status(400).json({error:"prompt is required"});
 try{const result=await executeTask(prompt,String(req.body.mode||"AUTO").toUpperCase(),String(req.body.offlineBaseUrl||""));res.json(result);}
 catch(e){res.status(502).json({error:e.message});}
});
app.get("/api/tasks/:id",auth,async(req,res)=>{
 try{res.json(JSON.parse(await fs.readFile(path.join(JOBS,`${req.params.id}.json`),"utf8")));}
 catch{res.status(404).json({error:"Task not found"});}
});
app.get("/api/tasks",auth,async(_req,res)=>{
 const names=(await fs.readdir(JOBS)).filter(x=>x.endsWith(".json"));
 const rows=await Promise.all(names.map(async n=>JSON.parse(await fs.readFile(path.join(JOBS,n),"utf8"))));
 res.json(rows.sort((a,b)=>b.createdAt.localeCompare(a.createdAt)));
});
app.get("/api/projects",auth,async(_req,res)=>{
 const ids=await fs.readdir(PROJECTS); res.json(ids);
});
app.get("/api/projects/:id",auth,async(req,res)=>{
 const dir=path.join(PROJECTS,req.params.id);
 try{const files=[];async function walk(d){for(const e of await fs.readdir(d,{withFileTypes:true})){const p=path.join(d,e.name);if(e.isDirectory())await walk(p);else files.push({path:path.relative(dir,p),content:await fs.readFile(p,"utf8")});}}await walk(dir);res.json({id:req.params.id,files});}
 catch{res.status(404).json({error:"Project not found"});}
});
const port=Number(process.env.PORT||8787);
app.listen(port,()=>console.log(`NASPO backend listening on ${port}`));
