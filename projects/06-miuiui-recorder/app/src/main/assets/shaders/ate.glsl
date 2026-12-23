uniform vec4 uVignette;
uniform vec4 uTone;
uniform vec2 uAspect;
uniform sampler2D uBase;
uniform float uSrgb;
uniform vec2 uStep;

/* Use linear display-relative Y for EV only. This is not scene-referred exposure. */
float attenuate(float y,float ev) {
    if(ev<=0.0)return y;
    float scale=exp2(-ev);
    if(uSrgb>.5){
        float l=y<=.04045?y/12.92:pow((y+.055)/1.055,2.4);
        l*=scale;
        return l<=.0031308?12.92*l:1.055*pow(l,1.0/2.4)-.055;
    }
    float l=y<.081?y/4.5:pow((y+.099)/1.099,1.0/.45);
    l*=scale;
    return l<.018?4.5*l:1.099*pow(l,.45)-.099;
}
vec4 neighbours(vec2 q,vec2 d){
    return vec4(texture2D(uBase,q+vec2(d.x,0.)).r,texture2D(uBase,q-vec2(d.x,0.)).r,
                texture2D(uBase,q+vec2(0.,d.y)).r,texture2D(uBase,q-vec2(0.,d.y)).r);
}
float base(float center,vec4 v){
    vec4 weights=1.0-smoothstep(vec4(.028),vec4(.15),abs(v-center));
    return (dot(v,weights)+center*1.5)/(1.5+dot(weights,vec4(1.)));
}
float structure(float y,vec2 uv) {
    float center=texture2D(uBase,uv).r;
    vec4 nearY=neighbours(uv,uStep*1.6);
    vec4 farY=neighbours(uv,uStep*5.5);
    float fine=base(center,nearY);
    float coarse=base(center,farY);
    vec4 delta=max(abs(nearY-center),abs(farY-center));
    float edge=max(max(delta.x,delta.y),max(delta.z,delta.w));
    float gate=smoothstep(.014,.055,edge)*(1.0-smoothstep(.105,.27,edge));
    gate*=smoothstep(.095,.32,y)*(1.0-smoothstep(.74,.97,y));
    gate*=1.0-smoothstep(.032,.105,abs(y-center));
    float band=.55*(center-fine)+.85*(fine-coarse);
    return gate*clamp(band,-.051,.051);
}
vec3 grade(vec3 rgb,vec2 uv) {
    vec2 d=(uv-uVignette.xy)*2.0*uAspect;
    float edge=smoothstep(.29,1.39,length(d)/uVignette.w);
    float y=dot(rgb,vec3(.2126,.7152,.0722));
    float protect=1.0-.85*uTone.w*(1.0-smoothstep(.22,.74,length(d)));
    if(y<=.0001)return rgb;
    float ev=uVignette.z*edge*smoothstep(.035,.24,y)*protect;
    float t=y;
    if(uTone.y>0.0)t+=uTone.y*structure(y,uv);
    /* Keep the toe unchanged. Max extra derivative from the smooth gate is 0.73*k. */
    t+=uTone.x*smoothstep(.06,.26,t)*t*(1.0-t)*(2.0*t-1.0);
    float shoulder=max(0.0,(t-.69)/.31);
    t-=uTone.z*shoulder*shoulder;
    float outY=attenuate(t,ev);
    float cap=1.0/max(max(rgb.r,rgb.g),max(.0001,rgb.b));
    return rgb*clamp(outY/y,0.0,cap);
}
