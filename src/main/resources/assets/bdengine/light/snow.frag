#version 330 core
in vec2 uv;
flat in float brightness;
out vec4 color;
void main(){
    if(dot(uv,uv)>1. || brightness<.045)discard;
    color=vec4(vec3(.77,.87,1.)*brightness,1.-smoothstep(.2,1.,dot(uv,uv)));
}
