#version 330 core
uniform mat4 vp,cabin;
uniform vec3 eye,offset,beam;
uniform float amount,clockTime,spread,fogRange;
uniform vec2 wind;
uniform bool menu;
uniform int torch;
out vec2 uv;
flat out vec4 flake;
void main(){
    float i=float(gl_VertexID/3)+1.;
    vec3 hash=fract(vec3(i)*vec3(.1031,.1030,.0973));
    hash+=dot(hash,hash.yxz+33.33);
    vec3 seed=fract((hash.xxy+hash.yzz)*hash.zyx);
    float phase=clockTime*(.8+.01*floor(seed.y*90.))+i;
    float fine=step(.66,seed.z);
    vec3 swirl=vec3(.21*sin(phase),.15*cos(phase+i),.16*cos(phase))*(1.-spread*.7);
    // Fine snow occupies a denser 16 m cell. Both cells wrap on the same 32 m period.
    float cell=mix(32.,16.,fine);
    vec3 delta=mod(seed*cell+offset+swirl-eye+.5*cell,cell)-.5*cell;
    vec3 p=eye+delta;
    float dist=length(delta);
    bool sheltered=(menu && all(lessThan(abs((cabin*vec4(p,1.)).xyz-vec3(0.,1.4,0.)),vec3(2.26,1.14,1.03))))
        || (p.y<4.7 && abs(p.x-20.)<5.6 && abs(p.z-40.)<6.)
        || (p.y<5. && abs(p.x-14.25)<14.4 && abs(p.z-9.75)<9.9);
    float limit=min(cell*.49,fogRange);
    if(sheltered || dist>limit || dist<.28){
        gl_Position=vec4(2.,2.,2.,1.);return;
    }
    int corner=gl_VertexID%3;
    uv=corner==0?vec2(-1,-1):corner==1?vec2(3,-1):vec2(-1,3);
    gl_Position=vp*vec4(p,1.);
    vec4 flow=vp*vec4(wind.x,-1.25,wind.y,0.);
    vec2 drift=flow.xy-flow.w*gl_Position.xy/max(.2,gl_Position.w);
    vec2 axis=length(drift)>.001?normalize(drift):vec2(0.,-1.);
    float radius=(.005+.007*seed.x)*(1.-.5*fine)*(menu?1.3:1.);
    gl_Position.xy+=vec2(-axis.y,axis.x)*uv.x*radius+axis*uv.y*(radius+.0028*min(14.,length(drift)));
    float a=smoothstep(.28,1.2,dist)*(1.-smoothstep(limit*.52,limit,dist))
        *smoothstep(0.,.04,amount-i/10000.);
    float lit=0.;
    if(torch!=0)lit=(torch==1?smoothstep(.88,.97,dot(delta/dist,beam)):.6)*(1.-smoothstep(1.,8.,dist));
    flake=vec4(vec3(.71,.83,1.)*(.25+.29*seed.y)+lit*vec3(.62,.65,.68),a*(.88-.3*fine));
}
