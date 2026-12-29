#version 330 core
layout(location=0) in vec3 position;
layout(location=1) in vec4 uv0;
uniform int lettering;
uniform bool sheet;
out vec4 tint;
layout(location=2) in vec4 encoded;
uniform mat4 vp,model;
out vec3 world,normal;
out vec2 uv;
flat out float emission;
void main(){
    if(sheet){
        const vec2 quad[6]=vec2[](vec2(0,0),vec2(1,0),vec2(1),vec2(0,0),vec2(1),vec2(0,1));
        vec2 face=quad[gl_VertexID%6];
        world=(model*vec4(face-.5,0,1)).xyz;
        normal=model[2].xyz;emission=255.;uv=vec2(face.x,1.-face.y);tint=vec4(1);
        gl_Position=vp*vec4(world,1);
        return;
    }
    vec4 p=model*vec4(position,1);
    world=p.xyz;
    normal=mat3(model)*(encoded.xyz*2.-1.);
    emission=round(encoded.a*255.);
    uv=lettering==1?encoded.xy:uv0.xy;
    tint=uv0;
    gl_Position=vp*p;
}
