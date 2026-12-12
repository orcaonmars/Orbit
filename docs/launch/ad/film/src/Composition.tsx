import React, { CSSProperties as Style } from "react";
import {AbsoluteFill, Easing, Img, OffthreadVideo, Sequence, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {Audio} from '@remotion/media';

const black='#050505',white='#faf8f4',amber='#ffb23b';
const clamp=(n:number)=>Math.min(1,Math.max(0,n));
const out=Easing.bezier(.13,.82,.17,1), sweep=Easing.bezier(.70,0,.22,1);
const t=(f:number,a:number,b:number,e=out)=>e(clamp((f-a)/(b-a)));
const at=(x:number,y:number,transform='',opacity=1):Style=>({position:'absolute',left:x,top:y,transform:'translate(-50%,-50%) '+transform,opacity});
const type=(size:number,weight=550):Style=>({fontSize:size,fontWeight:weight,letterSpacing:'-.059em',lineHeight:1.01,whiteSpace:'nowrap'});
const mono=(size:number):Style=>({font:'480 '+size+'px Mono',letterSpacing:'.025em',whiteSpace:'nowrap'});
const serif=(size:number):Style=>({font:'400 '+size+'px/1.02 Editorial',letterSpacing:'-.032em',whiteSpace:'nowrap'});
const useShot=()=>{const {width:w,height:h}=useVideoConfig();return {w,h,x:w/2,y:h/2,p:h>w,f:useCurrentFrame()};};
const mark=(d:number)=><Img src={staticFile('mark.svg')} width={d} height={d}/>;
const phase=[8,41,77,113,130,147,152,164,182];
const word=(children:React.ReactNode,r:number)=><div style={{overflow:'hidden',padding:'.1em',margin:'-.1em'}}><div style={{opacity:Math.min(1,r*2.8),transform:'translateY('+ (116*(1-r))+'%)'}}>{children}</div></div>;
const faces=[['Geist','geist_variable','100 900'],['Mono','geist_mono_variable','100 900'],['Editorial','instrument_serif_regular','400']];
const Fonts=()=> <style>{faces.map(([name,path,wt])=>'@font-face{font-family:'+name+';font-weight:'+wt+';src:url("'+staticFile(path+'.ttf')+'") format("truetype");font-display:block;}').join('')}</style>;

const Aperture=()=>{
 const {f,x,y,p}=useShot();
 const stage=f<44?0:f<73?1:f<102?2:3;
 const q=t(f,[0,44,73,102][stage],[50,80,110,144][stage]);
 const radius=[p?750:1050,575,425,326][stage]*(1-.065*q);
 const dx=[-radius*.28,0,0,0][stage],dy=[radius*.41,0,0,0][stage];
 const shift=[1.49,.98,.55,.26][stage]-.055*q;
 const photo=['001','051','097','132'][stage];
 return <AbsoluteFill style={{background:'#050505',overflow:'hidden'}}>
 <div style={{...at(x+dx,y+dy),width:radius*2,height:radius*2,borderRadius:'50%',boxShadow:'0 0 130px #ff54004d,0 0 18px #ff9000c0'}}>
 <Img src={staticFile('star.jpg')} style={{...at(radius,radius),width:radius*2/.692,maskImage:'radial-gradient(closest-side,black 69%,transparent 71%)'}}/>
 <div style={{...at(radius+radius*shift*.902,radius-radius*shift*.432),width:radius*2.04,height:radius*2.04,borderRadius:'50%',background:black,boxShadow:'0 0 7px #160500'}}/>
 </div>
 <div style={{...at(x,p?158:103),display:'flex',gap:13,alignItems:'center',...type(47,560)}}>{mark(46)}Orbit</div>
 <div style={{...at(x,p?1670:942),...mono(27),color:white}}>IMG_{photo}</div>
 <AbsoluteFill style={{background:'#fff5de',opacity:.24*(1-t(f,[4,44,73,102][stage],[11,51,80,109][stage]))}}/>
 </AbsoluteFill>;
};
const ContactSheet=()=>{
 const {f,w,h,x,y,p}=useShot();
 const arrive=t(f,0,69),second=t(f,93,123,sweep),exit=t(f,178,209,sweep);
 const zoom=(p?1.05:.669)+.05*(1-f/210)+1.95*Math.pow(1-arrive,2)+exit*.18;
 const opening=t(f,12,52);
 const size=(p?152:281);
 return <AbsoluteFill style={{background:black,overflow:'hidden'}}>
 <div style={{...at(x,y,'scale('+zoom+') rotate('+(-6*(1-arrive))+'deg)'),width:3356,height:1676}}>
 {[0,1].map(i=><div key={i} style={{position:'absolute',width:3356,height:838,top:i*838,overflow:'hidden',transform:'translate('+((i?1:-1)*(235*(1-arrive)+f*.42+280*exit))+'px,'+((i?1:-1)*(opening*(p?208:184)-exit*380))+'px)'}}>
 <Img src={staticFile('roll.jpg')} style={{position:'absolute',top:-i*838,width:3356}}/>
 </div>)}
 </div>
 <AbsoluteFill style={{background:'linear-gradient(0deg,#05050570,transparent 30%,#050505 46%,#050505 54%,transparent 70%,#05050570)',opacity:opening*(1-exit)}}/>
 <div style={{...at(x,y,'translateY('+(-second*180)+'px)',opening*(1-second)),...type(size,545)}}>200 photos.</div>
 <div style={{...at(x,y,'translateY('+((1-second)*170)+'px) scale('+(1-exit*.11)+')',second*(1-exit)),...type(p?146:246,530)}}>One message.</div>
 <AbsoluteFill style={{background:'#141312',opacity:exit}}/>
 <div style={{position:'absolute',top:h,left:w}}/>
 </AbsoluteFill>;
};
const Prompt=()=>{
 const {x,y,p,f}=useShot();
 const magnify=p?.9:1.29;
 const arrival=t(f,0,27),sent=t(f,98,124,sweep),reading=t(f,112,138),end=t(f,218,241,sweep);
 const ranges=[1,30,59,88,117,145,173,201];
 const part=Math.min(6,Math.floor(7*clamp((f-118)/99)));
 const progress=clamp((f-116)/102);
 const press=t(f,87,97,sweep)-t(f,97,111);
 const start=(1-arrival)*128;
 return <AbsoluteFill style={{backgroundColor:'#141312',overflow:'hidden'}}>
 <div style={{...at(x,y,'scale('+(magnify*(.96+arrival*.04+end*.13))+') translateY('+start+'px)',arrival*(1-end)),width:1000,height:640}}>
 <div style={{position:'absolute',top:-10,left:20,display:'flex',alignItems:'center',gap:16,...type(44,530)}}>{mark(54)}Orbit</div>
 <div style={{position:'absolute',top:132-36*sent,right:0,height:443-310*sent,width:1000-sent*132,background:sent>.5?'#2B2823':'#22201d',borderRadius:68-15*sent,border:'2px solid #34312c',boxSizing:'border-box',overflow:'hidden'}}>
 <div style={{position:'absolute',top:31,left:36,display:'flex',gap:17,opacity:1-sent,transform:'translateX('+(-273*t(f,1,61))+'px)'}}>
 {phase.map((n,i)=><div key={i} style={{width:132,height:132,position:'relative',transform:'translateY('+((1-t(f,i*2,i*2+22))*45)+'px)'}}><Img src={staticFile('frame'+n+'.jpg')} width={132} height={132} style={{borderRadius:24}}/><svg style={{position:'absolute',top:5,right:5}} width={40} height={40}><circle cx={20} cy={20} r={20} fill="#302e2b"/><path d="M13 13l14 14m0-14L13 27" stroke={white} strokeWidth={2.4}/></svg></div>)}
 </div>
 <div style={{position:'absolute',left:53,top:202-166*sent,...type(58,430),letterSpacing:'-.041em'}}>
 {word('Which photo shows totality?',t(f,20,53))}
 </div>
 <div style={{opacity:1-sent}}>
 <svg width="102" height="102" style={at(98,351)}><circle cx="51" cy="51" r="49" stroke="#46413a" strokeWidth="2" fill="#292622"/><path d="M28 51h46M51 28v46" stroke={white} strokeWidth="5" strokeLinecap="round"/></svg>
 <svg width="119" height="119" style={at(891,351,'scale('+(1-.16*press)+')')}><circle cx="59" cy="59" r="58" fill={amber}/><path d="M59 84V35M36 58l23-23 23 23" stroke="#251b13" strokeWidth="8" fill="none" strokeLinecap="round" strokeLinejoin="round"/></svg>
 </div>
 </div>
 <div style={{position:'absolute',left:18,top:332+64*(1-reading),opacity:reading}}>
 <div style={{display:'flex',alignItems:'center',gap:22,...type(48,470),letterSpacing:'-.033em'}}><div style={{transform:'rotate('+progress*600+'deg)'}}>{mark(56)}</div>Reading photos {ranges[part]} to {ranges[part+1]-1} of 200</div>
 <div style={{display:'flex',gap:14,marginTop:51}}>{Array.from({length:8},(_,i)=><div key={i} style={{height:55,width:55,borderRadius:15,background:'#34312c',overflow:'hidden'}}><div style={{height:'100%',opacity:clamp(8*progress-i),background:amber}}/></div>)}</div>
 <div style={{marginTop:25,width:705,height:12,borderRadius:8,overflow:'hidden',background:'#37332f'}}><div style={{width:705*progress,height:12,borderRadius:8,background:amber}}/></div>
 </div>
 </div>
 <div style={{...at(x,y+(p?535:471)),...type(p?34:26,420),letterSpacing:'-.012em',color:'#b6afa7',opacity:arrival*(1-end)}}>Demo · Large sets can use extra requests</div>
 <AbsoluteFill style={{background:'black',opacity:end}}/>
 </AbsoluteFill>;
};
const Find=()=>{
 const {x,y,p,f}=useShot();
 const r=t(f,0,54),e=t(f,136,167,sweep);
 const d=(p?1690:1730)+620*(1-r)-f*.63;
 return <AbsoluteFill style={{background:black}}>
 <Img src={staticFile("corona.jpg")} style={{...at(x+.025*d,y+.04*d,'',1-e),width:d,maskImage:'radial-gradient(closest-side,#000 55%,transparent 100%)'}}/>
 <div style={{...at(x,y-12,'scale('+(1+.18*e)+')',1-e),textAlign:'center'}}>
 <div style={{...mono(27),letterSpacing:'.18em',color:'#d6d3ca'}}>{word('PHOTO',t(f,9,34))}</div>
 <div style={{...serif(248),marginTop:-8}}>{word('147',t(f,12,43))}</div></div>
 </AbsoluteFill>;
};
const Compare=()=>{
 const {p,x,y,f}=useShot();
 const show=t(f,108,145,sweep);
 const titles=['A Sun in Hiding','The Day Went Quiet','A Minute of Midnight','Borrowed Night'];
 const close=t(f,345,382,sweep);
 const size=p?.98:1.1;
 return <AbsoluteFill style={{background:'#0b0b0b',overflow:'hidden'}}>
 <div style={{...at(x,y-(p?4:0),'scale('+size+') translateY('+(55*(1-t(f,0,38))-show*225)+'px)',1-t(f,98,132,sweep)),width:960,textAlign:'center'}}>
 <div style={{...type(72,450),letterSpacing:'-.043em'}}>{word('Give this shot a title.',t(f,0,34))}</div>
 <div style={{display:'inline-flex',alignItems:'center',gap:28,marginTop:65,...type(46,480),letterSpacing:'-.03em',color:amber,opacity:t(f,41,66),transform:'scale('+(1-.075*(t(f,74,86)-t(f,86,102)))+')',padding:'28px 49px',borderRadius:80,border:'2px solid #51422a',background:'#201d18'}}>
 <svg width={48} height={48} viewBox="0 0 48 48"><path d="M4 15h36l-9-9M44 33H8l9 9" fill="none" stroke={amber} strokeWidth="4" strokeLinecap="round" strokeLinejoin="round"/></svg>Ask another model</div></div>
 <div style={{...at(x,y+(1-show)*225,'scale('+(1+close*.07)+')',show),width:p?930:1500}}>
 <div style={{...type(p?95:123,550),textAlign:'center',marginBottom:p?102:47}}>Up to four answers.</div>
 {titles.map((title,i)=>{
 const row=t(f,115+i*41,151+i*41), current=t(f,115+i*41,136+i*41);
 return <div key={title} style={{display:'flex',height:p?190:155,alignItems:'center',gap:p?40:64,borderTop:'1px solid #474542',opacity:row,transform:'translateY('+(1-row)*75+'px)'}}>
 <span style={{...mono(p?31:34),color:amber}}>0{i+1}</span>
 <span style={{...serif(p?94:117),color:white,opacity:.4+.6*current}}>{title}</span>
 </div>})}</div>
 <div style={{...at(x,y),width:2300*close,height:2300*close,borderRadius:'50%',background:white}}/>
 </AbsoluteFill>;
};
const Choice=()=>{
 const {x,y,p,f}=useShot();
 const n=f<81?0:f<160?1:2;
 const move=n===2?1:t(f,n===0?0:81,n===0?28:107);
 const lines=['No Orbit account.','No ads.','No tracking.'];
 return <AbsoluteFill style={{background:white,color:black,textAlign:'center'}}>
 {n<2?<div style={at(x,y)}>
 <div style={{...at(0,-(p?254:170),'scale('+(.78+move*.22)+')',move)}}>
 <svg width={p?252:204} height={p?252:204} viewBox="0 0 200 200" fill="none" stroke={black} strokeWidth={11} strokeLinecap="round" strokeLinejoin="round">
 {n===0?<g transform="rotate(-38 100 100)"><circle cx="59" cy="100" r="42" fill={amber}/><path d="M101 100h81m-7 0v29m-26-29v18"/></g>:<g>{[33,110].map(a=><g key={a}><rect x={14} y={a} width={172} height={55} rx="18"/><circle cx="48" cy={a+27} r="10" stroke="none" fill="#f6a315"/><path d={'M111 '+(a+27)+'h43'}/></g>)}</g>}
 </svg></div>
 <div style={{...at(0,p?67:56),...type(p?129:170,570)}}>{word(n===0?'Your API key.':p?<>Or your own<br/>server.</>:'Or your own server.',move)}</div></div>:
 <div style={{...at(x,y),...type(p?115:172,585),textAlign:'left',lineHeight:1.08}}>
 {lines.map((s,i)=><div key={s}>{word(s,t(f,160+i*32,183+i*32))}</div>)}</div>}
 </AbsoluteFill>;
};
const Product=()=>{
 const {f,p,x,y,h}=useShot();
 const macro=t(f,0,66,sweep),turn=t(f,66,185,sweep),settle=t(f,181,226,sweep);
 const size=(p?1500:1110)+(1-macro)*2100-turn*(p?235:150)-settle*(p?275:60);
 const left=x-(1-macro)*361-settle*(p?0:506);
 const top=y+(1-macro)*573-settle*(p?349:0);
 const label=t(f,184,218);
 const imgStyle:Style={...at(left,top),height:size,width:size*2/3};
 return <AbsoluteFill style={{background:'black'}}>
 {f<66?<Img style={imgStyle} src={staticFile('limb.png')}/>:f<186?
 <Sequence from={66} durationInFrames={120} layout="none"><OffthreadVideo muted style={imgStyle} src={staticFile('turn.mp4')}/></Sequence>:
 <Img style={imgStyle} src={staticFile('totality.png')}/>}
 <div style={{...at(p?x:x+284,p?h*.695:y,'translateY('+((1-label)*62)+'px)',label),textAlign:'center'}}>
 <div style={{...type(p?172:210,610),letterSpacing:'-.072em'}}>Orbit</div>
 <div style={{...type(p?44:51,430),letterSpacing:'-.027em',marginTop:p?15:25}}>Free and open source.</div>
 <div style={{...type(p?58:63,565),letterSpacing:'-.04em',marginTop:p?69:82,color:amber,opacity:t(f,208,233)}}>Download for Android</div>
 <div style={{...mono(p?33:32),color:'#dfdfdb',letterSpacing:0,marginTop:26,opacity:t(f,215,242)}}>github.com/orcaonmars/Orbit</div></div>
 </AbsoluteFill>;
};
export const Film=()=> <AbsoluteFill style={{background:black,color:white,fontFamily:'Geist'}}>
 <Fonts/>
 <Sequence durationInFrames={130} name="Shutter"><Aperture/></Sequence>
 <Sequence from={130} durationInFrames={208} name="Two hundred frames"><ContactSheet/></Sequence>
 <Sequence from={338} durationInFrames={240} name="One message"><Prompt/></Sequence>
 <Sequence from={578} durationInFrames={167} name="Totality"><Find/></Sequence>
 <Sequence from={745} durationInFrames={375} name="Ask another model"><Compare/></Sequence>
 <Sequence from={1120} durationInFrames={308} name="Your choice"><Choice/></Sequence>
 <Sequence from={1428} durationInFrames={432} name="Orbit"><Product/></Sequence>
 <Audio src={staticFile("totality.wav")}/>
</AbsoluteFill>;
