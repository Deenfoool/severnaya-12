#version 330 core
uniform sampler2D seed,prev;
out vec4 color;
void main(){
    ivec2 p=ivec2(gl_FragCoord.xy);
    color=texelFetch(seed,p,0);
    if(color.a==0.)return;
    vec3 sum=texelFetch(prev,p+ivec2(1,0),0).rgb+texelFetch(prev,p-ivec2(1,0),0).rgb
        +texelFetch(prev,p+ivec2(0,1),0).rgb+texelFetch(prev,p-ivec2(0,1),0).rgb
        +texelFetch(prev,p+ivec2(0,88),0).rgb+texelFetch(prev,p-ivec2(0,88),0).rgb;
    color.rgb+=sum*.164;
}
