// 199 fictional partial phases and the one observed corona. Seeded for a repeatable exercise.
import sharp from "sharp";
import {zipSync} from "fflate";
import {writeFileSync} from "node:fs";
let seed=912;
const noise=()=> (seed=(Math.imul(1664525,seed)+1013904223)>>>0)/4294967296;
const table=Array.from({length:256*256},noise);
function texture(x,y){
 const i=Math.floor(x),j=Math.floor(y),u=x-i,v=y-j;
 const n=(x,y)=>table[(x&255)+256*(y&255)];
 return (1-u)*((1-v)*n(i,j)+v*n(i,j+1))+u*((1-v)*n(i+1,j)+v*n(i+1,j+1))-.5;
}
const clamp=x=>Math.min(1,Math.max(0,x));
function sun(size){
 const pixels=Buffer.alloc(size*size*3);
 const R=size*.346;
 for(let j=0,k=0;j<size;j++)for(let i=0;i<size;i++){
  const x=(i-size/2)/R,y=(j-size/2)/R;
  const rad=Math.sqrt(x*x+y*y),a=Math.atan2(y,x);
  const plasma=texture(x*6,y*6)*.13+texture(x*20,y*20)*.10+texture(x*76,y*76)*.17+texture(300*x,300*y)*.15+texture(x*285+50*texture(16*x,16*y),y*235)*.12;
  const striation=.5+texture(652*a,6*rad)*.42+texture(40*a,3*rad)*.35;
  const edge=clamp(.5+(1-rad)*R);
  const corona=(.07*Math.exp(-Math.abs(1-rad)*5)+.18*Math.exp(-Math.abs(1-rad)*37)+striation*Math.exp(-Math.abs(1-rad)*140)*.84);
  const base=(.87+plasma)*(.59+.58*Math.sqrt(clamp(1-rad*rad)))*edge;
  const l=base+corona;
  const grain=3+noise()*4;
  pixels[k++]=clamp(l*1.92)*248+grain;
  pixels[k++]=clamp(l*l*.93)*240+grain;
  pixels[k++]=clamp(l**4*.43)*230+grain;
 }
 return sharp(pixels,{raw:{width:size,height:size,channels:3}});
}
await sun(2048).jpeg({quality:97}).toFile('public/star.jpg');
const size=480;
const src=await sun(size).raw().toBuffer();
const files={},shots=[];
for(let id=1;id<=200;id++){
 const dist=(147-id)/(id<147?146:53);
 const t=Math.sign(dist)*(.104+1.81*Math.abs(dist)**.91);
 const ang= .46+.034*Math.sin(id*.129);
 const mx=.5+.346*t*Math.cos(ang),my=.5-.346*t*Math.sin(ang);
 const pixels=Buffer.from(src);
 for(let j=0,k=0;j<size;j++)for(let i=0;i<size;i++){
  const delta=Math.sqrt((i/size-mx)**2+(j/size-my)**2)-.353;
  const rim=clamp(.5+size*delta);
  const grain=4+noise()*4;
  for(let c=0;c<3;c++,k++)pixels[k]=pixels[k]*rim+grain*(1-rim);
 }
 const frame=id===147?sharp('public/corona.jpg').resize(size,size):sharp(pixels,{raw:{width:size,height:size,channels:3}});
 const num=String(id).padStart(3,'0');
 const label=Buffer.from(`<svg width="480" height="480"><text x="22" y="453" font-family="monospace" font-size="37" fill="#f6ebd7">${num}</text></svg>`);
 const img=await frame.composite([{input:label}]).jpeg({quality:87}).toBuffer();
 files['orbit-'+num+'.jpg']=new Uint8Array(img);
 shots.push({input:await sharp(img).resize(164,164).jpeg({quality:90}).toBuffer(),left:(id-1)%20*168,top:Math.floor((id-1)/20)*168});
 if([8,41,77,113,130,147,152,164,182].includes(id))writeFileSync('public/frame'+id+'.jpg',img);
}
await sharp({create:{width:3356,height:1676,channels:3,background:'#201e1b'}}).composite(shots).jpeg({quality:95}).toFile('public/roll.jpg');
writeFileSync('../eclipse-200.zip',zipSync(files,{level:0}));
