#version 330 core
uniform vec3 eye,beam;
uniform vec2 wind;
uniform float clockTime,strength,visibility,cloud;
uniform int torch;
uniform bool arrival;
uniform mat4 cabin;
in vec3 world;
in vec2 local;
in float opacity;
flat in vec2 seed;
flat in float airborne;
out vec4 color;

float hash(vec2 p){
    vec3 a=fract(p.xyx*vec3(.1031,.103,.0973));
    a+=dot(a,a.yzx+33.33);
    return fract((a.x+a.y)*a.z);
}
float driftNoise2D(vec2 p){
    vec2 i=floor(p),f=fract(p);
    f=f*f*(3.-2.*f);
    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),
               mix(hash(i+vec2(0,1)),hash(i+1.),f.x),f.y);
}
float shelter(vec2 center,vec2 size,vec2 dir){
    vec2 p=world.xz-center;
    vec2 d=abs(p)-size;
    float wall=smoothstep(.02,.85,max(d.x,d.y));
    vec2 lee=abs(p-dir*2.7)-size;
    return wall*mix(.18,1.,smoothstep(-1.,2.8,max(lee.x,lee.y)));
}
void main(){
    vec3 ray=world-eye;
    float dist=length(ray);
    float alpha=opacity*smoothstep(.36,1.35,dist)*(1.-smoothstep(.38,1.,dist/visibility));
    vec2 dir=wind/max(length(wind),.01);
    alpha*=shelter(vec2(14.25,9.75),vec2(14.4,9.9),dir)*shelter(vec2(20.,40.),vec2(5.6,6.),dir);
    if(arrival&&all(lessThan(abs((cabin*vec4(world,1.)).xyz-vec3(0.,1.4,0.)),vec3(2.45,1.3,1.15))))discard;
    if(alpha<.001)discard;
    float endFade=smoothstep(0.,.32,local.x)*(1.-smoothstep(.56,1.,local.x));
    float h=local.y*.5+.5;
    // Periodic eddies match the atmospheric clock wrap. Translation comes from transport.
    vec2 eddy=vec2(sin(.73*clockTime+seed.x),cos(.61*clockTime+seed.y));
    vec2 q=vec2(local.x*3.2,local.y*1.6)+seed+.64*eddy;
    vec2 gradient;
    float curl=.5+.5*psrdnoise(q*.64,vec2(0),.55*clockTime,gradient);
    q+=vec2(gradient.y,-gradient.x)*(.07+.07*strength);
    float grain=.53*driftNoise2D(q)+.32*driftNoise2D(q*vec2(2.6,3.8))+.15*driftNoise2D(q*vec2(5.,9.));
    float density=smoothstep(.23,.82,grain+.22*(curl-.5));
    float profile=airborne>.5?smoothstep(0.,.12,h)*(1.-smoothstep(.08,.58+.42*curl,h)):
        1.-smoothstep(.08,.99,abs(local.y+.17*(curl-.5)));
    alpha*=endFade*density*profile;
    float glow=0.;
    if(torch!=0)glow=(torch==1?smoothstep(.88,.975,dot(ray/dist,beam)):.6)*(1.-smoothstep(1.,8.,dist));
    vec3 tint=mix(vec3(.29,.38,.48),vec3(.50,.60,.69),strength)*(.98-.13*cloud);
    color=vec4(tint+glow*vec3(.56,.52,.45),alpha);
}
