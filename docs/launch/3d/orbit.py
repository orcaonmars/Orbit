import bpy as b, math,re,xml.etree.ElementTree as ET
from math import sin,cos,pi
from mathutils import Vector,Quaternion
from pathlib import Path
D=Path(__file__).parent
s=b.data.scenes.new('Totality')
b.context.window.scene=s
r=s.render
try:r.engine='CYCLES'
except TypeError: raise
r.resolution_x,r.resolution_y=1600,2400
r.film_transparent=True
r.image_settings.color_mode='RGBA'
s.view_settings.view_transform='Standard'
s.cycles.max_bounces=3
s.cycles.use_denoising=True
s.world=b.data.worlds.new('Dusk')
s.world.color=(.042,.05,.07)
def obj(name,data,p=(0,0,0)):
 o=b.data.objects.new(name,data)
 s.collection.objects.link(o)
 o.location=p
 return o
def mat(name,c,m=0,g=.2,end=None):
 a=b.data.materials.new(name)
 a.use_nodes=True
 t=a.node_tree
 f=next(n for n in t.nodes if n.type=='BSDF_PRINCIPLED')
 f.inputs['Base Color'].default_value=(*c,1)
 f.inputs['Metallic'].default_value=m
 f.inputs['Roughness'].default_value=g
 if end:
  f.inputs['Emission Strength'].default_value=1
  f.inputs['IOR'].default_value=1
  def node(k,x):
   n=t.nodes.new('ShaderNode'+k);n.location=(x,350);return n
  v=node('TexCoord',-980)
  dot=node('VectorMath',-780);dot.operation='DOT_PRODUCT'
  dot.inputs[1].default_value=(.312,-.891,0)
  add=node('Math',-580);add.operation='ADD';add.inputs[1].default_value=.795
  ramp=node('ValToRGB',-380)
  for e,col in zip(ramp.color_ramp.elements,(c,end)):e.color=(*col,1)
  for u,i,w,j in [(v,0,dot,0),(dot,1,add,0),(add,0,ramp,0),(ramp,0,f,'Emission Color')]:t.links.new(u.outputs[i],w.inputs[j])
  f.inputs[0].default_value=(0,0,0,1)
 return a
steel=mat('Rhodium',(.56,.59,.64),1,.135)
body=mat('Graphite',(.115,.125,.14),.94,.29)
glass=mat('Obsidian',(.0006,.0008,.0012),.12,.105)
seal=mat('Gasket',(.003,.004,.006),.45,.32)
optic=mat('Sapphire',(.003,.012,.038),.65,.16)
def mesh(name,verts,faces,mats,p=(0,0,0)):
 me=b.data.meshes.new(name)
 me.from_pydata(verts,[],faces)
 for a in mats:me.materials.append(a)
 return obj(name,me,p)
def shell(name,w,h,radius,levels,p=(0,0,0)):
 V=[];F=[];N=132
 for k,(z,d,a) in enumerate(levels):
  for i in range(4):
   x=(1 if i in (0,3) else -1)*(w/2-radius)
   y=(1 if i<2 else -1)*(h/2-radius)
   for j in range(33):
    t=(i+j/32)*pi/2
    V.append((x+(radius-d)*cos(t),y+(radius-d)*sin(t),z))
  if k:
   for j in range(N):
    u=k*N+j;v=k*N+(j+1)%N
    F.append((u-N,v-N,v,u))
 F.extend([tuple(reversed(range(N))),tuple(range(len(V)-N,len(V)))])
 o=mesh(name,V,F,[l[2] for l in levels],p)
 for i,f in enumerate(o.data.polygons):
  f.material_index=(i//N+1 if i<len(F)-2 else (0 if i==len(F)-2 else len(levels)-1))
  f.use_smooth=i<len(F)-2
 return o
shell('Unibody',7.3,15.5,1.06,[(-.44,.15,body),(-.41,.065,body),(-.35,.012,steel),(-.30,0,body),(.224,0,body),(.25,.004,body),(.311,.064,steel),(.32,.09,steel),(.323,.108,seal)])
shell('Crystal',7.105,15.305,.962,[(.32,.028,seal),(.348,0,seal),(.377,.002,glass),(.405,.015,glass),(.428,.042,glass),(.441,.081,glass),(.445,.14,glass)])
for y,h in [(3.45,2.65),(.81,1.3)]:
 for a,d in [(seal,0),(body,.06)]:
  o=shell('Key',.345-d,h-d,.15-d/2,[(-.06,.03,a),(0,0,a),(.043,.012,a),(.067,.04,steel if d else a),(.07,.06,a)],(3.60+d*1.35,y,-.032))
  o.rotation_euler.y=pi/2
for i,(rad,a) in enumerate([(.192,seal),(.162,body),(.151,glass),(.091,optic),(.062,glass)]):
 mesh('Aperture',[(rad*cos(j*pi/48),7.16+rad*sin(j*pi/48),.446+i*.0003) for j in range(96)],[tuple(range(96))],[a])
# Sample the supplied path commands and semicircular arcs
for path,a in zip(ET.parse(D/'mark.svg').getroot().findall('{*}path'),[mat('Ivory',(1,1,.956),end=(1,.776,.509)),mat('Sun',(1,.723,.171),end=(1,.287,.012))]):
 it=iter(re.findall('[A-Z]|[0-9.]+',path.get('d')))
 pts=[]
 def point():return complex(float(next(it)),float(next(it)))
 for op in it:
  if op in 'ML':pts.append(point());continue
  if op=='Z':break
  u=pts[-1]
  if op=='A':
   for _ in range(5):next(it)
   v=point()
   fn=lambda t:(u+v)/2+(u-v)/2*complex(cos(pi*t),-sin(pi*t))
  elif op=='Q':
   c,v=point(),point()
   fn=lambda t:(1-t)**2*u+2*t*(1-t)*c+t*t*v
  else:
   c,d,v=point(),point(),point()
   fn=lambda t:(1-t)**3*u+3*t*(1-t)**2*c+3*t*t*(1-t)*d+t**3*v
  pts.extend(fn(j/64) for j in range(1,65))
 if abs(pts[-1]-pts[0])<.001:pts.pop()
 mesh(a.name,[((z.real-54)*.066,(54-z.imag)*.066,.446) for z in pts],[tuple(range(len(pts)))],[a])
def box(p,target,w,h,power,col):
 l=b.data.lights.new('Strip','AREA')
 l.shape='RECTANGLE';l.size=w;l.size_y=h;l.energy=power;l.color=col
 o=obj('Strip',l,p)
 o.rotation_euler=(Vector(target)-o.location).to_track_quat('-Z','Y').to_euler()
box((8,4,-5),(3,2,0),1.3,9,1150,(1,.56,.21))
box((6,-6,-7),(3,-4,0),2,5,350,(.72,.8,1))
box((-9,16,4),(-3,4,0),2,6,500,(.77,.86,1))
box((0,11,3),(0,6,0),8,2,600,(1,.94,.87))
box((-4,-10,1),(0,-6,0),6,2,430,(.7,.79,1))
box((11,2,5),(3,1,0),14,2,470,(1,.69,.37))
box((-12,-1,1),(-3,0,0),15,2,520,(.72,.82,1))
cam=obj('Portrait',b.data.cameras.new('Portrait'))
s.camera=cam
cam.data.lens=112
def pose(yaw,tilt,roll):
 v=Vector((sin(yaw)*cos(tilt),sin(tilt),cos(yaw)*cos(tilt)))
 cam.location=v*54.8
 cam.data.shift_x=.008+.004*(yaw-.52)/.79
 cam.rotation_mode='QUATERNION'
 cam.rotation_quaternion=(Quaternion((1,0,0),-pi/2)@(Quaternion((1,0,0),pi/2)@v).to_track_quat('Z','Y'))@Quaternion((0,0,1),roll)
def shoot(name,pct=25,n=4):
 pose(*poses[name])
 r.resolution_percentage=pct;s.cycles.samples=n
 r.filepath=str(D/(name+('.png' if pct==100 else '-test.png')))
 b.ops.render.render(write_still=True,scene=s.name)
poses={'totality':(.52,-.105,-.012),'limb':(1.31,-.32,-.32)}

def turn(i):
 t=i/119
 t=t*t*(3-2*t)
 pose(*(a+(b-a)*t for a,b in zip(poses['limb'],poses['totality'])))
 r.resolution_percentage=40
 s.cycles.samples=5
 r.filepath=str(D/('arc%03d.png'%i))
 b.ops.render.render(write_still=True,scene=s.name)
if __name__=='__main__':
 import sys
 if 'turn' in sys.argv:
  for i in range(120):turn(i)
 else:
  for name in poses:shoot(name,100,16)

