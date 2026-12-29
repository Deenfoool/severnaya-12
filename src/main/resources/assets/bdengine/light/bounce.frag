#version 330 core
uniform sampler2D cells;
uniform sampler2DShadow shadows;
uniform vec4 axis[60],hue[60],source[60];
uniform float power[60];
uniform mat4 project[60];
uniform int kind[60],count;
uniform vec2 grid;
out vec4 color;
const ivec2 D[6]=ivec2[6](ivec2(1,0),ivec2(-1,0),ivec2(0,88),ivec2(0,-88),ivec2(0,1),ivec2(0,-1));
const vec3 N[6]=vec3[6](vec3(-1,0,0),vec3(1,0,0),vec3(0,-1,0),vec3(0,1,0),vec3(0,0,-1),vec3(0,0,1));
void main(){
    ivec2 p=ivec2(gl_FragCoord.xy);
    int z=p.y%88,y=p.y/88;
    color=vec4(0);
    if(p.x==0||p.x==127||z==0||z==87||y==0||y==15||texelFetch(cells,p,0).a>.5)return;
    vec3 w=(vec3(p.x,y,z)+.5)*.25-vec3(1,.5,1);
    float faces=0.;
    for(int f=0;f<6;f++){
        vec4 mat=texelFetch(cells,p+D[f],0);
        if(mat.a<.5)continue;
        faces++;
        vec3 direct=vec3(0);
        for(int i=0;i<count;i++){
            vec3 d=source[i].xyz-w;
            float dist=length(d),r=axis[i].w;
            if(dist>=r||power[i]==0.)continue;
            vec3 l=kind[i]==2?-axis[i].xyz:d/max(.001,dist);
            float a=dot(N[f],l);
            if(a<=0.)continue;
            float fall=1.-smoothstep(.555*r,r,dist);
            if(kind[i]!=2)fall*=smoothstep(.18,.54,dot(-l,axis[i].xyz))/(.65+dist*dist);
            if(fall<=0.)continue;
            if(hue[i].a>.5){
                vec4 h=project[i]*vec4(w,1.);
                if(h.w<=0.)continue;
                vec3 q=h.xyz/h.w*.5+.5;
                if(any(greaterThan(abs(q-.5),vec3(.497,.497,.5))))continue;
                vec2 tile=vec2(i%8,i/8);
                fall*=texture(shadows,vec3((tile+q.xy)/grid,q.z-.00004));
            }
            direct+=a*fall*hue[i].rgb*source[i].w*power[i];
        }
        color.rgb+=pow(mat.rgb,vec3(2.2))*min(direct,vec3(4.))*.19;
    }
    color.a=1.-faces*.075;
}
