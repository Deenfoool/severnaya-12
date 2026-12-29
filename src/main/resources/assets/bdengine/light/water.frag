#version 330 core
in vec2 uv;
in float shine;
out vec4 color;
void main(){color=vec4(.64,.82,.91,shine*(1.-smoothstep(.2,1.1,length(uv))));}
