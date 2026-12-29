#version 330 core
in vec2 pos;
uniform mat4 rays;
uniform float cloud,menuTime,skyTime,aurora;
out vec4 color;
float noise(vec2 p){
    vec3 a=fract(p.xyx*vec3(.1031,.103,.0973));
    a+=dot(a,a.yzx+33.33);
    return fract((a.x+a.y)*a.z);
}
void main(){
    vec3 ray=normalize((rays*vec4(pos,0,1)).xyz);
    float h=max(0.,ray.y);
    vec3 sky=mix(vec3(.046,.070,.116),vec3(.005,.011,.036),sqrt(h));
    vec2 p=ray.xz/(1.+h)*410.;
    float s=noise(floor(p));
    float star=smoothstep(.991,1.,s)*(1.-smoothstep(.0,.32,length(fract(p)-.5)));
    sky+=vec3(.64,.77,.94)*star*smoothstep(.02,.24,h);
    float d=distance(ray,normalize(vec3(-1.,.51,.64)));
    sky+=vec3(.65,.8,1.)*(.22*exp(-d*11.)+.79*(1.-smoothstep(.031,.033,d)));
    if((menuTime>=0. || aurora>.001) && h>.035){
        float t=(menuTime>=0.?menuTime:skyTime)*.12, a=ray.z+.37*ray.x;
        float bend=a+.036*sin(12.*a+t)+.017*sin(17.*a-1.6*t);
        float edge=h-(.23+.065*sin(6.*bend+t)+.04*sin(8.*bend-.73*t));
        float strands=.73+.18*sin(163.*bend+.4*t)+.09*sin(283.*bend-t);
        float curtain=smoothstep(-.032,.012,edge)*exp(-9.*max(edge,0.))*strands;
        sky+=mix(vec3(.026,.26,.177),vec3(.143,.065,.22),smoothstep(.0,.21,edge))*curtain*(menuTime>=0.?1.:aurora);
    }
    color=vec4(mix(sky,vec3(.046,.070,.116)*(1.-.55*sqrt(h)),cloud*cloud),1.);
}
