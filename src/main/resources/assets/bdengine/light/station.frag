#version 330 core
in vec3 world,normal;
in vec2 uv;
flat in float emission;
out vec4 color;
uniform sampler2D albedo,skins,rawDepth,bounce;
uniform mat4 invProject[60];
const vec2 disk[12]=vec2[12](vec2(.13,.16),vec2(-.37,.13),vec2(.23,-.42),vec2(-.13,.53),
    vec2(-.46,-.39),vec2(.64,.13),vec2(-.67,.43),vec2(.46,.61),
    vec2(.05,-.86),vec2(.79,-.49),vec2(-.92,-.19),vec2(-.28,.94));
vec4 indirect(vec3 p){
    vec3 c=(p+vec3(1,.5,1))*4.;
    if(any(lessThan(c,vec3(.5)))||any(greaterThan(c,vec3(127.5,14.5,87.5))))return vec4(0,0,0,1);
    float y=c.y-.5;
    vec2 uv=vec2(c.x,c.z+88.*floor(y))/vec2(128.,1408.);
    return mix(texture(bounce,uv),texture(bounce,uv+vec2(0,1./16.)),fract(y));
}
uniform vec4 axis[60],hue[60];
uniform float power[60],bulb[60];
uniform sampler2DShadow shadows;
uniform mat4 project[60];
uniform vec4 source[60];
uniform int kind[60],count;
uniform vec3 eye,beam,lens;
uniform int carry;
uniform float flash;
uniform mat4 torchVP,torchInverse;
uniform float cloud;
uniform float exposure,opacity;
uniform mat4 cabin;
uniform bool arrival;
uniform int lettering,mode;
uniform bool sheet;
uniform sampler2D inkPage;
in vec4 tint;
uniform vec2 grid;

float torchShadow(vec3 n,float cosine){
    vec4 clip=torchVP*vec4(world+n*.0015,1.);
    if(clip.w<=0.)return 0.;
    vec3 q=clip.xyz/clip.w*.5+.5;
    float edge=max(abs(q.x-.5),abs(q.y-.5));
    if(edge>.496||q.z<0.||q.z>=1.)return 0.;
    vec2 uv=(vec2(count%8,count/8)+q.xy)/grid;
    vec2 texel=1./vec2(textureSize(shadows,0));
    vec4 plane=vec4(n,-dot(n,world))*torchInverse;
    vec2 slope=abs(plane.z)>1e-6?clamp(-plane.xy/plane.z,vec2(-.35),vec2(.35)):vec2(0.);
    float bias=.00000045+(.000009+.000018*(1.-cosine))/max(.12,clip.w);
    float lit=0.;
    for(int k=0;k<12;k++){
        vec2 o=disk[k]*1.35;
        lit+=texture(shadows,vec3(uv+texel*o,q.z-bias+dot(slope,o/1024.)));
    }
    return lit/12.;
}
float visibility(int i,vec3 n,float cosine){
    if(hue[i].w<.5)return 1.;
    bool parallel=kind[i]==2;
    vec4 h=project[i]*vec4(world+n*(parallel?.006:.009),1.);
    if(h.w<=0.)return 0.;
    vec3 q=h.xyz/h.w*.5+.5;
    float edge=max(abs(q.x-.5),abs(q.y-.5));
    if(edge>.495||q.z<0.||q.z>1.)return 0.;
    vec2 tile=vec2(i%8,i/8);
    vec2 pos=(tile+q.xy)/grid;
    vec2 pixel=1./vec2(textureSize(shadows,0));
    float bias=parallel?.00035:(.00010+.00022*(1.-cosine))/max(.3,h.w);
    float depth=q.z-bias;
    // Receiver-plane depth correction keeps sloped surfaces from shadowing themselves.
    vec4 plane=vec4(n,-dot(n,world))*invProject[i];
    vec2 slope=abs(plane.z)>.00001?clamp(-plane.xy/plane.z,vec2(-.7),vec2(.7)):vec2(0);
    float limit=min(7.,(.5-edge)*1024.-1.);
    float search=min(limit,parallel?4.:6.);
    float gap=0.,blockers=0.;
    for(int j=0;j<6;j++){
        vec2 o=disk[2*j]*search;
        float z=texture(rawDepth,pos+o*pixel).r;
        float dz=depth+dot(slope,o/1024.)-z;
        if(dz>bias){gap+=dz;blockers++;}
    }
    float radius=.84;
    if(blockers>0.){
        // Perspective depth is affine in 1/z. Sun depth is linear.
        radius+=gap/blockers*(parallel?54.:(kind[i]==1?495.:295.));
    }
    radius=min(radius,limit);
    float visible=0.;
    for(int j=0;j<12;j++){
        vec2 o=disk[j]*radius;
        visible+=texture(shadows,vec3(pos+pixel*o,depth+dot(slope,o/1024.)));
    }
    return visible*(1.-smoothstep(.295,.495,edge))/12.;
}
uniform bool instrumentGlass,panelLight;
uniform float fogRange,haze;
float shelter(vec3 p){
    vec3 a=abs(p-vec3(14.25,2.,9.75))-vec3(14.25,3.,9.75);
    vec3 b=abs(p-vec3(20.,2.,40.))-vec3(5.6,2.7,6.);
    return 1.-smoothstep(0.,.4,min(max(max(a.x,a.y),a.z),max(max(b.x,b.y),b.z)));
}
// Length of the camera ray inside a room. Fog starts beyond the window.
float indoors(vec3 center,vec3 halfSize,vec3 ray){
    vec3 travel=(center-eye+mix(-halfSize,halfSize,step(vec3(0.),ray)))/
        (ray+mix(vec3(-.00001),vec3(.00001),step(vec3(0.),ray)));
    return clamp(min(travel.x,min(travel.y,travel.z)),0.,1.);
}
uniform int recorder;
uniform vec2 rollTime;
uniform sampler2D history;
uniform mat4 chartSpace;
vec3 chartInk(vec3 local){
    // Local -Z touches the pen. Positive rotation carries fresh ink towards -X.
    float age=fract(atan(-local.x,-local.z)/6.28318530718);
    float level=(local.y+.185)/.348;
    float sampleAge=fract(rollTime.x-age)*rollTime.y;
    int j=int(floor(sampleAge)),ch=recorder-1;
    float a=texelFetch(history,ivec2(j%128,j/128),0)[ch];
    float b=texelFetch(history,ivec2((j+1)%128,(j+1)/128),0)[ch];
    if(b<0. && sampleAge<=rollTime.x*rollTime.y)b=a;
    vec2 grid=vec2(sampleAge*96./rollTime.y,level*40.);
    vec2 width=clamp(fwidth(grid),.015,1.);
    vec2 lines=(1.-smoothstep(vec2(.02),width+.02,abs(fract(grid+.5)-.5)))*(1.-width);
    vec3 paper=mix(vec3(.91,.855,.72),vec3(.62,.42,.3),max(lines.x,lines.y)*.65);
    float hour=abs(fract(grid.x*.25+.5)-.5);
    paper*=1.-.20*(1.-smoothstep(.006,.006+.25*width.x,hour));
    float diff=abs(level-mix(a,b,fract(sampleAge)));
    float aa=clamp(fwidth(level),.003,.045);
    float ink=1.-smoothstep(.004,.004+aa,diff);
    return mix(paper,ch==0?vec3(.49,.08,.04):vec3(.04,.12,.34),min(a,b)<0.?0.:ink);
}
void main(){
    if(instrumentGlass){
        float edge=1.-abs(dot(normalize(normal),normalize(eye-world)));
        float fresnel=.04+.96*pow(clamp(edge,0.,1.),5.);
        color=vec4(mix(vec3(.30,.44,.49),vec3(.69,.78,.85),fresnel),.022+.48*fresnel);
        return;
    }
    if(carry>=2){
        if(mod(gl_FragCoord.x+gl_FragCoord.y,4.)<1.6)discard;
        color=vec4((carry==2?vec3(.18,.95,.72):vec3(1.,.26,.14))*(.55+.45*abs(normalize(normal).y)),1.);
        return;
    }
    float dist=length(eye-world);
    float outside=1.-shelter(world);
    vec3 horizon=mix(vec3(.046,.070,.116),vec3(.17,.218,.268),haze);
    float air=dist;
    if(outside>.001 && shelter(eye)>.99){
        bool station=eye.z<26.;
        air*=1.-(station?indoors(vec3(14.25,2.,9.75),vec3(14.25,3.,9.75),world-eye)
                        :indoors(vec3(20.,2.,40.),vec3(5.6,2.7,6.),world-eye));
    }
    float mist=carry==0?smoothstep(fogRange*.16,fogRange,air)*max(outside,1.-shelter(eye)):0.;
    if(mist>=.9999){color=vec4(horizon,1.);return;}
    if(lettering==0&&emission<60.){color=vec4(mix(mix(vec3(.18,.21,.23),vec3(1.,.959,.826),bulb[int(emission)]),horizon,mist),1.);return;}
    vec3 n=normalize(normal),v=normalize(eye-world);
    bool tube=lettering==0 && emission>=60. && emission<120.;
    bool snowSurface=emission==253. && lettering==0 && carry==0;
    vec3 paint=(emission==252. || emission==253. || emission==254. || tube)?texture(skins,uv).rgb:texture(albedo,uv).rgb;
    if(recorder!=0){
        vec3 local=(chartSpace*vec4(world,1.)).xyz;
        if(abs(local.y+.011)<.18 && length(local.xz)>.16){
            if(recorder<0)paint=vec3(.21,.19,.16);
            else paint=chartInk(local);
        }
    }
    if(panelLight){color=vec4(paint*.95+.06,1.);return;}
    if(sheet)paint=mix(vec3(.91,.855,.73),vec3(.097,.075,.05),texture(inkPage,uv).r);
    float alpha=1.;
    if(lettering==1){
        vec4 ink=mode==0?vec4(1):texture(albedo,uv);
        if(mode==2)ink=vec4(1,1,1,ink.r);
        alpha=ink.a*tint.a*opacity;
        paint=min(ink.rgb*tint.rgb,vec3(.69));
        n=normalize(cross(dFdx(world),dFdy(world)));
        if(dot(n,v)<0.)n=-n;
        if(alpha<.004)discard;
    }
    if(carry==1){
        const vec3 palette[10]=vec3[10](vec3(.20,.29,.30),vec3(.10,.14,.16),vec3(.93,.52,.145),
            vec3(.24,.205,.168),vec3(.35,.293,.224),vec3(.69,.49,.25),vec3(.112,.13,.149),
            vec3(.275,.314,.33),vec3(.43,.48,.48),vec3(.87,.41,.09));
        if(emission>=130.&&emission<140.){
            vec3 grain=paint;
            paint=palette[int(emission)-130]*(.77+.53*grain.r);
        }
        vec3 up=vec3(0,1,0);
        float diffuse=.52+.44*max(0.,dot(n,normalize(up+v*.5)));
        float rim=pow(1.-clamp(dot(n,v),0.,1.),3.);
        vec3 lit=paint*diffuse+vec3(.105,.14,.18)*rim;
        if(emission==139.&&flash>0.)lit=vec3(.48,1.,.63);
        if(tube&&flash>0.)lit=vec3(1.,.83,.56);
        color=vec4(lit,1.);
        return;
    }
    // Continuous wind ribs in world metres. Attenuate detail before it aliases in the distance.
    if(snowSurface){
        float nearSnow=1.-smoothstep(14.,55.,dist);
        vec2 p=world.xz;
        float crosswind=p.y-.22*p.x+.32*sin(p.x*.69)+.15*sin(dot(p,vec2(.86,.61)));
        float crest=sin(crosswind*4.2+.67*cos(p.x*.41));
        float fine=sin(crosswind*10.4+.84*crest+.74*sin(p.x*1.14));
        vec3 ripple=vec3(-.22+.22*cos(.69*p.x),0.,1.);
        n=normalize(n+ripple*(.103*crest+.042*fine*nearSnow)*nearSnow);
        paint*=.976+.024*nearSnow*crest+.026*sin(.37*p.x+.64*p.y);
    }
    vec3 base=pow(paint,vec3(2.2));
    if(tube){
        int i=int(emission)-60;
        float on=power[i]*smoothstep(0.,.5,source[i].w);
        if(on>0.){
            float rim=abs(dot(n,v));
            vec3 glow=hue[i].rgb*(1.04+.15*rim)*(.87+.16*paint);
            color=vec4(mix(mix(paint*.24,glow,sqrt(on)),horizon,mist),1.);
            return;
        }
    }
    vec4 field=indirect(world+n*.32);
    float contact=smoothstep(.04,.9,field.a);

    vec3 night=mix(vec3(.0007,.001,.002),vec3(.004,.008,.018),outside)*(1.-.56*cloud);
    vec3 ambient=(night*(.78+.3*n.y)+field.rgb*.48)*mix(.68,1.,contact);
    if(snowSurface){
        float sky=clamp(dot(n,vec3(-.38,.36,.83)),0.,1.);
        ambient*=mix(.72,1.34,sky)*(1.-.12*cloud);
    }
    vec3 light=ambient,spec=vec3(0);
    if(arrival){
        vec3 p=(cabin*vec4(world,1.)).xyz;
        vec3 delta=vec3(0.,2.29,0.)-p;
        vec3 localN=mat3(cabin)*n;
        vec3 edge=smoothstep(vec3(1.95,.85,.82),vec3(2.28,1.12,1.04),abs(p-vec3(0.,1.5,0.)));
        float interior=1.-max(edge.x,max(edge.y,edge.z));
        light+=vec3(.69,.41,.19)*interior*(.15+max(0.,dot(localN,normalize(delta))))/(.8+dot(delta,delta));
        light+=vec3(.044,.067,.105)*(1.-interior)*(.62+.38*n.y);
        vec3 rear=vec3(p.x-2.27,p.y-1.,abs(p.z)-.83);
        light+=vec3(.52,.018,.004)*smoothstep(2.,2.35,p.x)/(1.+7.*dot(rear,rear));
    }
    for(int i=0;i<count;i++){
        vec3 delta=source[i].xyz-world;
        float d2=dot(delta,delta);
        int k=kind[i];
        float radius=axis[i].w; if(d2>radius*radius||power[i]==0.)continue;
        float dist=sqrt(d2);
        vec3 l=delta/max(.001,dist);
        float falloff=(1.-smoothstep(.555*radius,radius,dist))/(.65+d2);
        vec3 tint=hue[i].rgb*power[i]*.80;
        if(k==0){
            falloff*=smoothstep(.18,.54,dot(-l,axis[i].xyz));
        }else if(k==1){
            falloff*=smoothstep(.22,.62,dot(-l,axis[i].xyz));
        }else{
            l=-axis[i].xyz;
            falloff=1.-smoothstep(.67*radius,radius,dist);
        }
        float nl=max(0.,dot(n,l));
        if(nl*falloff<.00015)continue;
        float vis=visibility(i,n,nl);
        vec3 radiance=tint*source[i].w*falloff*vis;
        light+=radiance*nl;
        // Rough dielectric GGX, correlated Smith visibility and grazing-angle Fresnel.
        float nv=max(.025,dot(n,v));
        vec3 h=normalize(l+v);
        float nh=max(0.,dot(n,h));
        float rough=emission==252.?.23:emission==251.?.34:snowSurface?.72:n.y>.9?.52:.76;
        float a2=rough*rough*rough*rough;
        float d=nh*nh*(a2-1.)+1.;
        float D=a2/(3.14159*d*d);
        float G=.5/max(.001,nl*sqrt(nv*nv*(1.-a2)+a2)+nv*sqrt(nl*nl*(1.-a2)+a2));
        vec3 f0=emission==251.?mix(vec3(.48),paint,.5):vec3(emission==252.?.018:.034);
        vec3 F=f0+(1.-f0)*pow(1.-clamp(dot(h,v),0.,1.),5.);
        spec+=radiance*nl*D*G*F;
    }
    if(flash>0.){
        vec3 delta=world-lens;
        float angle=dot(beam,normalize(delta));
        float spot=smoothstep(.875,.968,angle)+.6*smoothstep(.974,.998,angle);
        vec3 power=flash>1.5?vec3(6.,4.,1.95):vec3(16.,15.2,12.8)*spot;
        float nl=max(0.,dot(n,-normalize(delta)));
        if(nl>0. && (spot>0.||flash>1.5))
            {
                vec3 radiance=power*torchShadow(n,nl)/(1.+dot(delta,delta));
                light+=radiance*nl;
                if(emission==251.||emission==252.){
                    vec3 halfVector=normalize(v-normalize(delta));
                    float nh=max(0.,dot(n,halfVector)),nv=max(.04,dot(n,v));
                    float a2=emission==251.?.014:.004;
                    float denom=1.+nh*nh*(a2-1.);
                    float distribution=a2/(3.14159*denom*denom);
                    float fresnel=emission==251.?.48:.018;
                    fresnel+=(1.-fresnel)*pow(1.-clamp(dot(v,halfVector),0.,1.),5.);
                    spec+=radiance*nl*distribution*fresnel/(4.*max(.05,nl*nv));
                }
            }
    }
    if(lettering==1){
        // Matt ink and enamel scatter diffuse light without a specular hotspot.
        spec=vec3(0.);
        light=min(light,vec3(1.15));
    }
    vec3 hdr=(base*light*(emission==251.?.45:1.)+spec)*exposure;
    vec3 mapped=hdr*(1.+hdr*.14)/(1.+hdr);
    vec3 result=pow(max(mapped,vec3(0.)),vec3(1./2.2));
    color=vec4(mix(result,horizon,mist),alpha);
}

