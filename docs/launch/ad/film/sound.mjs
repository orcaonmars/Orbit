// Recreate the 31 s cut using the two recordings named in README.md.
// Usage: node sound.mjs path/to/presto.ogg path/to/shutter.mp3
import {execFileSync} from 'node:child_process';
const [, ,strings, shutter]=process.argv;
if(!strings||!shutter)throw Error("Supply the performance and shutter recordings. See README.md.");
const edit=[
  '[0:a]atrim=start=145.55:end=175.9,asetpts=PTS-STARTPTS,afade=t=in:d=0.086,afade=t=out:st=30:d=0.33,volume=2.8dB,adelay=650:all=1[orchestra]',
  '[1:a]aresample=48000,asplit=4[a][b][c][d]',
  '[a]atrim=start=1.905:end=2.74,asetpts=PTS-STARTPTS,volume=-4dB,adelay=35:all=1[first]',
  '[b]atrim=start=6.305:end=7.1,asetpts=PTS-STARTPTS,volume=-10dB,adelay=1170:all=1[next]',
  '[c]atrim=start=1.905:end=2.74,asetpts=PTS-STARTPTS,volume=-11dB,adelay=1640:all=1[last]',
  '[d]atrim=start=6.305:end=7.1,asetpts=PTS-STARTPTS,volume=-8dB,adelay=9590:all=1[find]',
  // Count samples after the limiter. Its timestamps can trim 239 samples off a 31 s mix.
  '[orchestra][first][next][last][find]amix=inputs=5:normalize=0,alimiter=level=false:limit=.78:latency=true,aresample=48000,apad,atrim=end_sample=1488000[out]'
].join(';');
execFileSync('ffmpeg',['-loglevel','error','-y','-i',strings,'-i',shutter,'-filter_complex',edit,'-map','[out]','-ar','48000','-ac','2','public/totality.wav']);
