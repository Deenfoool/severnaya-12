#version 330 core
uniform mat4 vp;
uniform vec3 eye, offset;
uniform float amount,clockTime;
uniform vec2 wind;
uniform bool menu;
uniform mat4 cabin;
out vec2 uv;
flat out float brightness;
void main(){
    float i=float(gl_VertexID/3)+1.;
    vec3 hash=fract(vec3(i)*vec3(.1031,.1030,.0973));
    hash+=dot(hash,hash.yxz+33.33);
    vec3 seed=fract((hash.xxy+hash.yzz)*hash.zyx);
    vec3 swirl=vec3(.23*sin(clockTime*1.7+i),.29*cos(clockTime*1.2+i),.19*cos(clockTime*1.6+i));
    vec3 delta=mod(seed*32.+offset+swirl-eye+16.,32.)-16.;
    vec3 p=eye+delta;
    float dist=length(delta);
    // Keep snow outside the same station footprint used for night lighting.
    bool sheltered=(menu && all(lessThan(abs((cabin*vec4(p,1.)).xyz-vec3(0.,1.4,0.)),vec3(2.26,1.14,1.03))))
        || (p.y<4.7 && abs(p.x-20.)<5.6 && abs(p.z-40.)<6.);
    if(sheltered || dist>15.9 || dist<.2 || (p.y<5. && abs(p.x-14.25)<14.4 && abs(p.z-9.75)<9.9)){
        gl_Position=vec4(2.,2.,2.,1.);return;
    }
    int corner=gl_VertexID%3;
    uv=corner==0?vec2(-1,-1):corner==1?vec2(3,-1):vec2(-1,3);
    gl_Position=vp*vec4(p,1.);
    vec2 drift=(vp*vec4(wind.x,-1.25,wind.y,0.)).xy;
    vec2 axis=drift/max(.001,length(drift));
    gl_Position.xy+=(vec2(-axis.y,axis.x)*uv.x*.008+axis*uv.y*(.012+.003*length(drift)))
        *(.55+seed.x)*(menu?1.6:1.);
    brightness=(.18+.28*seed.y)*smoothstep(.2,1.,dist)*(1.-smoothstep(8.,16.,dist))
        *smoothstep(0.,.04,amount-i/10000.);
}
