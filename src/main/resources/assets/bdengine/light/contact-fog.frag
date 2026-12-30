#version 330 core
in vec2 uv;
out vec4 result;
uniform sampler2D sceneColor,sceneDepth;
uniform sampler2DShadow atlas;
uniform mat4 invProjection,camera,torchVP;
uniform vec3 lens,beam;
uniform vec2 tile,grid;
uniform float haze,time;
uniform int torch;
vec3 positionAt(vec2 u){
    vec4 p=invProjection*vec4(u*2.-1.,texture(sceneDepth,u).r*2.-1.,1.);
    return p.xyz/p.w;
}
void main(){
    vec2 pixel=1./vec2(textureSize(sceneColor,0));
    vec3 p=positionAt(uv);
    float dist=length(p);
    vec3 ray=mat3(camera)*(p/max(dist,.001)),origin=camera[3].xyz;
    vec3 glow=vec3(0);
    float occ=0.;
    vec3 n=normalize(cross(dFdx(p),dFdy(p))+vec3(1e-8));
    if(dot(n,p)>0.)n=-n;
    for(int k=0;k<8;k++){
        float angle=.785398*float(k);
        vec2 axis=vec2(cos(angle),sin(angle));
        vec3 c=texture(sceneColor,uv+axis*pixel*mix(3.,7.,float(k%2))).rgb;
        glow+=c*smoothstep(.72,.99,dot(c,vec3(.27,.58,.15)));
    }
    // GTAO: integrate the cosine-weighted visible arc of four view-space slices.
    if(dist<18.){
        vec3 viewDir=-normalize(p);
        float visible=0.,unoccluded=0.;
        for(int k=0;k<4;k++){
            float angle=(float(k)+.25)*.785398;
            vec2 axis=vec2(cos(angle)*pixel.x/pixel.y,sin(angle));
            vec3 tangent=normalize(vec3(cos(angle),sin(angle),0.)-viewDir*dot(viewDir,vec3(cos(angle),sin(angle),0.)));
            float nx=dot(n,tangent),ny=max(.0001,dot(n,viewDir)),tilt=atan(nx,ny);
            float projected=length(vec2(nx,ny));
            for(int side=-1;side<=1;side+=2){
                float normalAngle=tilt*float(side),limit=clamp(normalAngle+1.570796,0.,3.141593);
                float horizon=cos(limit);
                for(int j=1;j<=2;j++){
                    vec3 d=positionAt(uv+axis*float(side*j)*clamp(.055/-p.z,.001,.025))-p;
                    float radius=length(d),candidate=dot(viewDir,d)/max(.001,radius);
                    horizon=max(horizon,mix(candidate,cos(limit),smoothstep(.05,.32,radius)));
                }
                float h=acos(clamp(horizon,-1.,1.));
                visible+=projected*(cos(normalAngle)-cos(2.*h-normalAngle)+2.*h*sin(normalAngle));
                unoccluded+=projected*(cos(normalAngle)-cos(2.*limit-normalAngle)+2.*limit*sin(normalAngle));
            }
        }
        occ=1.-clamp(visible/max(.001,unoccluded),0.,1.);
    }
    vec3 scatter=vec3(0);
    if(torch==1){
        float extent=min(14.,dist),stepLen=extent/8.;
        for(int i=0;i<8;i++){
            vec3 w=origin+ray*((float(i)+.5)*stepLen),d=w-lens;
            float cone=smoothstep(.88,.96,dot(normalize(d),beam));
            if(cone<=0.)continue;
            vec4 clip=torchVP*vec4(w,1.);
            vec3 q=clip.xyz/clip.w*.5+.5;
            if(clip.w<=0.||any(lessThan(q,vec3(0)))||any(greaterThan(q,vec3(1))))continue;
            float lit=texture(atlas,vec3((tile+q.xy)/grid,q.z-.000001));
            scatter+=vec3(.065,.064,.059)*stepLen*cone*lit/(1.+dot(d,d)*.38);
        }
    }
    vec3 w=origin+ray*min(dist,45.)*.55;
    float outdoors=smoothstep(0.,2.,max(max(-w.x,w.x-28.5),max(-w.z,w.z-19.5)));
    float mist=haze*outdoors*smoothstep(6.,40.,dist)*(.5+.5*snoise(w.xz*.08+vec2(time*.12,0)));
    result=vec4(glow*.017+scatter+mist*vec3(.019,.024,.03),1.-occ*.48);
}
