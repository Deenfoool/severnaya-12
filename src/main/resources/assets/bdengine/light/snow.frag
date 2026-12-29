#version 330 core
in vec2 uv;
flat in vec4 flake;
out vec4 color;
void main(){
    float d=dot(uv,uv);
    if(d>1.)discard;
    color=vec4(flake.rgb,flake.a*(1.-smoothstep(.06,1.,d)));
}
