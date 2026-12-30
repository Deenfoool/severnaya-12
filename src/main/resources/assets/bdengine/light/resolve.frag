#version 330 core
in vec2 uv;
out vec4 result;
uniform sampler2D sceneColor,effects;
void main(){
    vec2 size=vec2(textureSize(sceneColor,0)),p=1./size;
    vec3 scene=fxaa(sceneColor,uv*size,size,uv-p,uv+p*vec2(1,-1),uv+p*vec2(-1,1),uv+p,uv).rgb;
    vec4 fx=texture(effects,uv);
    result=vec4(scene*fx.a+fx.rgb,1.);
}
