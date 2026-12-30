#version 330 core
uniform mat4 vp;
uniform sampler2D terrain;
uniform vec3 eye;
uniform vec2 origin,wind,travel;
uniform float strength,clockTime,visibility;
out vec3 world;
out vec2 local;
out float opacity;
flat out vec2 seed;
flat out float airborne;

vec3 random3(float k){
    vec3 a=fract(k*vec3(.1031,.11369,.13787));
    a+=dot(a,a.yzx+19.19);
    return fract((a.xxy+a.yzz)*a.zyx);
}
float elevation(vec2 p){
    return textureLod(terrain,(p-origin)/48.+.5,0.).r;
}
void main(){
    float id=float(gl_InstanceID)+1.;
    vec3 a=random3(id), b=random3(id+711.);
    vec2 dir=wind/max(length(wind),.01), lateral=vec2(-dir.y,dir.x);
    // Two transport speeds, both periodic under a 64 metre displacement.
    float fast=step(.61,b.y);
    vec2 delta=mod(a.xy*32.+travel*(1.+fast*.5)-eye.xz+16.,32.)-16.;
    float range=min(15.,visibility*.87);
    float phase=a.z*6.283185+clockTime*(.59+.34*fast);
    float pulse=smoothstep(-.86,.8,sin(phase)+.35*sin(.37*clockTime+id));
    float fade=(1.-smoothstep(range*.62,range,length(delta)))*pulse;
    if(fade<.002){
        gl_Position=vec4(2.,2.,2.,1.);return;
    }
    // Six contiguous spans share their edges. A low sheet and a lifted core
    // give a different silhouette when looking across and along the wind.
    int face=gl_VertexID/36;
    int k=gl_VertexID%36;
    const vec2 corners[6]=vec2[](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));
    vec2 st=corners[k%6];
    float u=(float(k/6)+st.x)/6.;
    float v=st.y*2.-1.;
    float span=mix(2.4,6.8,b.x)*(.75+.4*strength);
    float width=mix(.17,.75,b.z)*(.75+.38*strength);
    float bend=sin(u*5.+phase)*.31+.22*cos(u*8.-.46*clockTime+id);
    vec2 center=eye.xz+delta+dir*((u-.5)*span)+lateral*(width*bend);
    vec2 p=center;
    airborne=float(face);
    if(face==0)p+=lateral*v*width;
    else p+=lateral*(.36*v*width*sin(phase+u*3.));
    float h=elevation(p);
    float upwind=elevation(p-dir*.82);
    float slope=clamp(upwind-h,-.25,.45);
    float loft=(.14+.52*strength*strength)*(.5+.7*b.z)*(.65+.35*pulse);
    loft+=max(0.,slope)*.78;
    float rise=face==0?.034+.04*strength:mix(.008,loft,st.y);
    world=vec3(p.x,h+rise,p.y);
    local=vec2(u,v);
    seed=a.yz*37.;
    opacity=fade*mix(sqrt(strength),strength,.55)*(.12+.20*b.x)*(1.-smoothstep(.15,.55,h-upwind));
    gl_Position=vp*vec4(world,1.);
}
