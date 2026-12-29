#version 330 core
uniform mat4 vp;
uniform vec3 startAt;
uniform float volume,fall,seconds;
uniform int kind;
out vec2 uv;
out float shine;
void main(){
    float i=float(gl_VertexID/6);
    float seed=fract(sin(i*12.32)*413.14);
    float t=fract(i*.75487766+seconds*(kind==1?1.68:kind==2?2.45:5.5));
    float a=i*2.39996+(kind==2?seconds*4.:0.);
    float r=kind==1?(.042+t*.22)*sqrt(seed):kind==2?.153*(1.-t*.72):(.004+.003*volume)*seed;
    vec3 p=startAt+vec3(r*cos(a),-fall*t*(.45+.55*t),r*sin(a));
    int corner=gl_VertexID%6;
    uv=vec2(corner==1||corner==2||corner==4?1:-1,corner==2||corner==4||corner==5?1:-1);
    gl_Position=vp*vec4(p,1.);
    gl_Position.xy+=uv*vec2(.0028+.0016*volume,kind==1?.037:.013);
    shine=(.21+.46*seed)*min(1.,volume*2.);
}
