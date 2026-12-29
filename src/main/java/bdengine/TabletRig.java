package bdengine;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.opengl.GL33C.*;

final class TabletRig implements AutoCloseable {
    private static final float PAPER_W = .237f, PAPER_H = .302f;
    private static final int WIDTH = 448, HEIGHT = 560, LEFT = 31, TOP = 65, LINE_HEIGHT = 44;
    private static final float PAGE_Z = .017f;
    private static final double TURN_SECONDS = .43;
    private static final Font HAND = new Font("Segoe Print", Font.ITALIC, 24);

    private final Carry gloves;
    private Scene.Group writingHand, supportingHand;
    private double reachTime;
    private static final double LINE_RETURN=.23, LETTER=.052;
    private int program, texture, box, taper, hexagon;
    private final List<Integer> buffers = new ArrayList<>();
    private boolean visible;
    private double lift, lagX, lagY, stride, phase, approach, writingTime, turnTime;
    private int direction;
    private List<String> lines = List.of();
    private List<String> incoming = List.of();
    private int pageNumber = 1, incomingNumber = 1, row, character;
    private float cursorX;
    private float contactX, contactY;
    private boolean dirty = true, writing, turnSwitched;
    private float[][] advances = new float[0][];

    TabletRig(Scene scene) {
        gloves = new Carry(scene);
    }

    boolean visible() {
        return visible;
    }

    boolean turning(){return direction!=0;}

    boolean writing() {
        return writing;
    }

    boolean drawing() {
        return lift > 0;
    }

    void visible(boolean visible) {
        this.visible = visible;
    }

    void page(List<String> lines, int pageNumber, int turnDirection) {
        var next = List.copyOf(lines);
        if (turnDirection == 0 || !visible) {
            if (direction == 0 && this.pageNumber == pageNumber && this.lines.equals(next)) return;
            direction = 0;
            setPage(next, pageNumber);
            return;
        }
        incoming = next;
        incomingNumber = pageNumber;
        turnTime = 0;
        turnSwitched = false;
        direction = Integer.signum(turnDirection);
        writing = false;
    }

    private void setPage(List<String> lines, int number) {
        this.lines = lines;
        pageNumber = number;
        dirty = true;
        writing = false;
    }

    void write(List<String> nextLines) {
        var next = List.copyOf(nextLines);
        if (direction != 0) setPage(incoming, incomingNumber);
        direction = 0;
        if (next.equals(lines)) return;
        int line = writing ? row : 0;
        int prefix = writing ? character : 0;
        if (!writing) {
            while (line < lines.size() && line < next.size() && lines.get(line).equals(next.get(line))) line++;
            if (line < lines.size() && line < next.size()) {
                String before = lines.get(line), after = next.get(line);
                while (prefix < before.length() && prefix < after.length() && before.charAt(prefix) == after.charAt(prefix)) prefix++;
            }
        }
        lines = next;
        row = Math.min(line, lines.size());
        character = row < lines.size() ? Math.min(prefix, lines.get(row).length()) : 0;
        dirty = true;
        writing = row < lines.size();
        writingTime = 0;
    }

    void update(double dt, double dx, double dy, double travel) {
        double decay = Math.exp(-dt * 12);
        lagX = clamp(lagX * decay + dx * .38, -.17, .17);
        lagY = clamp(lagY * decay - dy * .38, -.13, .13);
        stride += (Math.min(1, travel / Math.max(.0001, dt * 2.35)) - stride) * (1 - decay);
        phase += travel * 4.15;
        lift = clamp(lift + (visible ? 4 : -5) * dt, 0, 1);
        reachTime=clamp(reachTime+dt*(writing?2.45:-2.1),0,1);
        approach=reachTime*reachTime*(3-2*reachTime);
        if (direction != 0) {
            turnTime += dt;
            if (!turnSwitched && turnTime >= TURN_SECONDS * .5) {
                setPage(incoming, incomingNumber);
                turnSwitched = true;
            }
            if (turnTime >= TURN_SECONDS) direction = 0;
        }
        if (!writing) return;
        if (!visible) {
            writing = false;
            return;
        }
        if (approach < 1) return;
        writingTime += dt;
        while (writing && writingTime >= LETTER) {
            writingTime -= LETTER;
            character++;
            if (character > lines.get(row).length()) {
                row++;
                character = 0;
                writingTime = -LINE_RETURN;
                if (row >= lines.size()) writing = false;
            }
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private void initialize() {
        if (program != 0) return;
        program = Lighting.program("""
            #version 330 core
            layout(location=0) in vec3 position;
            layout(location=1) in vec3 n;
            layout(location=2) in vec2 st;
            uniform mat4 mvp, model;
            out vec3 normal;
            out vec2 uv;
            void main(){
                normal=mat3(transpose(inverse(model)))*n;
                uv=st;
                gl_Position=mvp*vec4(position,1);
            }
            """, """
            #version 330 core
            uniform vec3 paint;
            uniform sampler2D ink;
            uniform float cursor, row;
            uniform int paper;
            in vec3 normal;
            in vec2 uv;
            out vec4 color;
            void main(){
                vec3 n=normalize(normal);
                vec3 base=paint;
                float grain=fract(sin(dot(floor(uv*vec2(448.,560.)),vec2(12.9898,78.233)))*43758.5453)-.5;
                if(paper!=0 && uv.x>=0.){
                    vec2 px=uv*vec2(448.,560.);
                    float rule=(1.-smoothstep(.2,1.55,abs(mod(px.y-94.+22.,44.)-22.)))*step(52.,px.y)*step(px.y,512.);
                    float margin=(1.-smoothstep(.25,1.5,abs(px.x-23.)))*step(49.,px.y);
                    base=mix(base,vec3(.54,.65,.63),rule*.43);
                    base=mix(base,vec3(.67,.37,.31),margin*.58);
                    float track=floor((px.y-50.)/44.);
                    float showing=step(px.x,cursor);
                    if(track<row || px.y<43. || px.y>515.) showing=1.;
                    else if(track>row) showing=0.;
                    base=mix(base,vec3(.16,.18,.17),texture(ink,uv).a*showing);
                }
                float lit=.64+.34*max(0.,dot(n,normalize(vec3(-.25,.65,1.))));
                color=vec4((base+grain*.035)*lit,1.);
            }
            """);
        texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        box = cuboid();
        hexagon = tube(1);
        taper = tube(0);
        buildHands();
    }

    private void redrawInk() {
        if (!dirty) return;
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        advances = new float[lines.size()][];
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.setFont(HAND.deriveFont(17f));
            g.drawString("СЕВЕРНАЯ — 12", LEFT, 31);
            g.drawString(Integer.toString(pageNumber), WIDTH - 43, HEIGHT - 23);
            for (int i = 0; i < lines.size(); i++) {
                String s = lines.get(i);
                boolean crossed=pageNumber<=DutyBook.PAGES&&s.startsWith("~");
                if(crossed)s=" "+s.substring(1);
                advances[i] = new float[s.length() + 1];
                if (s.isEmpty()) continue;
                Font font = HAND.canDisplayUpTo(s) < 0 ? HAND : new Font(Font.SERIF, Font.ITALIC, 25);
                TextLayout layout = new TextLayout(s, font, g.getFontRenderContext());
                float factor = Math.min(1, (WIDTH - LEFT - 19) / layout.getAdvance());
                Graphics2D line = (Graphics2D)g.create();
                line.translate(LEFT, TOP + i * LINE_HEIGHT + 22);
                line.scale(factor, 1);
                layout.draw(line, 0, 0);
                if(crossed){
                    line.setStroke(new java.awt.BasicStroke(2.2f));
                    line.drawLine(1,-7,(int)layout.getAdvance()+3,-10);
                }
                line.dispose();
                for (int j = 1; j <= s.length(); j++) {
                    var hit = java.awt.font.TextHitInfo.trailing(j - 1);
                    advances[i][j] = layout.getCaretInfo(hit)[0] * factor;
                }
            }
        } finally {
            g.dispose();
        }
        var pixels = org.lwjgl.system.MemoryUtil.memAlloc(WIDTH * HEIGHT * 4);
        int rowLength = glGetInteger(GL_UNPACK_ROW_LENGTH);
        int skipRows = glGetInteger(GL_UNPACK_SKIP_ROWS), skipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        try {
            for (int y = 0; y < HEIGHT; y++)
                for (int x = 0; x < WIDTH; x++) pixels.putInt(image.getRGB(x, y));
            pixels.flip();
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, WIDTH, HEIGHT, 0, GL_BGRA, GL_UNSIGNED_BYTE, pixels);
            dirty = false;
        } finally {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, rowLength);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, skipRows);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipPixels);
            org.lwjgl.system.MemoryUtil.memFree(pixels);
        }
    }

    // Each path is a series of joint centres and radii in millimetres.
    // Shared rings keep the knuckles closed where the fingers curl.
    private void leather(int material, int... joints) {
        int count=joints.length/4;
        Vector3f[] centers=new Vector3f[count];
        for(int i=0;i<count;i++)centers[i]=new Vector3f(joints[4*i],joints[4*i+1],joints[4*i+2]).mul(.001f);
        Vector3f up=new Vector3f(0,0,1);
        net.minecraft.world.phys.Vec3[] previous=null;
        for(int i=0;i<count;i++){
            Vector3f axis=new Vector3f(centers[Math.min(i+1,count-1)]).sub(centers[Math.max(i-1,0)]).normalize();
            if(Math.abs(axis.dot(up))>.98f)up.set(0,1,0);
            Vector3f side=new Vector3f(axis).cross(up).normalize();
            up.set(side).cross(axis).normalize();
            var ring=new net.minecraft.world.phys.Vec3[16];
            for(int k=0;k<16;k++){
                double angle=(k/2)*Math.PI/4;
                float r=joints[4*i+3]*(k%2==0?.000001f:.001f);
                Vector3f v=new Vector3f(centers[i]).fma(r*(float)Math.cos(angle),side).fma(r*(float)Math.sin(angle),up);
                ring[k]=new net.minecraft.world.phys.Vec3(v.x,v.y,v.z);
            }
            if(previous!=null)for(int k=0;k<16;k+=2){
                int n=(k+2)%16;
                gloves.shape(material,new net.minecraft.world.phys.Vec3[]{previous[k],ring[k],previous[k+1],ring[k+1],
                    previous[n],ring[n],previous[n+1],ring[n+1]});
            }
            previous=ring;
        }
    }

    private Scene.Group finishHand(){
        var group=gloves.arm;
        gloves.scene.bake(group);
        gloves.arm=new Scene.Group();
        return group;
    }

    private void buildHands(){
        gloves.arm=new Scene.Group();
        // Pencil tip is the origin. The barrel rests on the middle finger,
        // between a hooked index finger and the thumb on the near side.
        leather(133, 66,-3,40,18, 83,-13,45,29, 103,-35,53,28, 122,-61,63,24);
        leather(134, 95,-11,52,15, 77,8,56,15, 57,22,48,12, 39,20,36,10, 30,12,29,8, 29,9,27,5);
        leather(133, 88,-14,36,12, 62,-8,24,11, 42,-7,19,10, 32,0,19,8, 31,3,21,5);
        leather(133, 96,-26,40,12, 72,-33,22,11, 58,-25,16,10, 59,-16,23,8);
        leather(134, 104,-39,47,10, 84,-48,32,10, 70,-40,21,9, 69,-32,23,7);
        leather(133, 95,-32,59,17, 74,-23,54,16, 54,-10,44,13, 40,0,37,11, 36,4,36,7);
        writingHand=finishHand();
        // Wrap around the wood, with the thumb resting on the front margin.
        leather(133, -177,-137,14,25, -159,-103,-3,28, -151,-74,-8,22);
        for(int i=0;i<4;i++){
            int y=-55-18*i;
            leather(133,-150,y,-8,10, -133,y+4,-23,10, -110+i*4,y+6,-25,8);
        }
        leather(134,-163,-96,8,16, -148,-77,21,14, -129,-62,29,13, -110,-55,29,11, -105,-54,28,7);
        supportingHand=finishHand();
        gloves.tube(130,.023,.34,.041,.077,0,0,0,0,12);
        gloves.tube(131,-.009,.042,.032,.046,0,0,0,0,12);
        gloves.tube(132,.021,.029,.043,.045,0,0,0,0,12);
        gloves.scene.bake(gloves.arm);
    }

    private void sleeve(int shader,Matrix4f camera,Vector3f wrist,float side){
        Vector3f elbow=new Vector3f(side<0?-.294f:.405f,side<0?-.395f:-.315f,-.14f);
        elbow.y-=(float)(.43*(1-lift));
        Vector3f axis=elbow.sub(wrist);
        float length=axis.length();
        Matrix4f pose=new Matrix4f(camera).translate(wrist)
            .rotateTowards(axis.normalize(),new Vector3f(0,1,0)).scale(1,1,length/.34f);
        gloves.render(shader,gloves.arm,pose);
    }

    void draw(int shader, Matrix4f view, Matrix4f projection) {
        if (lift == 0) return;
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE5);
        int oldTexture = glGetInteger(GL_TEXTURE_BINDING_2D), oldVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int oldVbo = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        boolean cull = glIsEnabled(GL_CULL_FACE);
        try {
            initialize();
            redrawInk();
            glClear(GL_DEPTH_BUFFER_BIT);
            glDisable(GL_CULL_FACE);
            var vp = new Matrix4f().perspective(1.22f, Math.max(1.25f, projection.m11() / projection.m00()), .01f, 12);
            var board = boardPose();
            var paper = new Matrix4f(board).translate(0, -.006f, PAGE_Z);
            if (direction != 0) {
                float t = (float)(turnTime / TURN_SECONDS);
                float flip = Math.min(t, 1 - t) * 2;
                paper.translate(0, PAPER_H / 2, 0).rotateX(-1.54f * flip)
                    .rotateZ(direction * .12f * flip).translate(0, -PAPER_H / 2, 0);
            }

            var hand = rightPose(paper);
            var grip = new Matrix4f(hand).rotateZ(-1.32f).rotateX(.60f);
            // Leave a visible length of sharpened wood below the pinch.
            hand.translate(.012f,.0031f,.0085f);
            glUseProgram(shader);
            glUniform1i(glGetUniformLocation(shader, "carry"), 1);
            Lighting.matrix(shader, "vp", new Matrix4f(vp).mul(view));
            var camera = new Matrix4f(view).invert();
            gloves.render(shader,supportingHand,new Matrix4f(camera).mul(board));
            sleeve(shader,camera,board.transformPosition(new Vector3f(-.174f,-.132f,.012f)),-1);
            gloves.render(shader,writingHand,new Matrix4f(camera).mul(hand));
            sleeve(shader,camera,hand.transformPosition(new Vector3f(.118f,-.056f,.062f)),1);

            glUseProgram(program);
            glBindTexture(GL_TEXTURE_2D, texture);
            glUniform1i(glGetUniformLocation(program, "ink"), 5);
            glUniform1f(glGetUniformLocation(program, "cursor"), cursorX);
            glUniform1f(glGetUniformLocation(program, "row"), writing ? row : 1000);
            drawBoard(vp, board);
            solid(vp, box, new Matrix4f(paper).scale(PAPER_W, PAPER_H, .002f), .89f, .85f, .72f, true);
            drawPencil(vp, grip);
        } finally {
            glActiveTexture(GL_TEXTURE5);
            glBindTexture(GL_TEXTURE_2D, oldTexture);
            glActiveTexture(unit);
            glBindVertexArray(oldVao);
            glBindBuffer(GL_ARRAY_BUFFER, oldVbo);
            if (cull) glEnable(GL_CULL_FACE);
            glUseProgram(shader);
            glUniform1i(glGetUniformLocation(shader, "carry"), 0);
            Lighting.matrix(shader, "vp", new Matrix4f(projection).mul(view));
        }
    }

    private Matrix4f boardPose() {
        float hidden = (float)((1 - lift) * (1 - lift));
        float lateral = (float)(stride * Math.sin(phase));
        float vertical = (float)(stride * Math.sin(phase * 2));
        return new Matrix4f().translation((float)(-.188 + .059 * approach + lateral * .011 - lagX * .23 - .065 * hidden),
                (float)(-.083 + .053 * approach + vertical * .008 + lagY * .23 - hidden * .43), -.467f)
            .rotateY((float)(-.18 + lagX)).rotateX((float)(-.24 + lagY - hidden * .51))
            .rotateZ((float)(.11 + lateral * .033 - approach * .07));
    }

    private Matrix4f rightPose(Matrix4f paper) {
        float x=contactX,y=contactY,liftOff=0,stroke=0;
        cursorX=WIDTH;
        if(writing && row<advances.length){
            var cells=advances[row];
            int next=Math.min(character+1,cells.length-1);
            float progress=(float)Math.max(0,writingTime/LETTER);
            cursorX=LEFT+cells[character]+progress*(cells[next]-cells[character]);
            x=(cursorX/WIDTH-.5f)*PAPER_W;
            y=(.5f-(TOP+row*LINE_HEIGHT+16)/(float)HEIGHT)*PAPER_H;
            if(writingTime<0){
                float u=(float)(1+writingTime/LINE_RETURN);
                float blend=u*u*(3-2*u);
                float[] last=advances[row-1];
                x+=(1-blend)*last[last.length-1]*PAPER_W/WIDTH;
                y+=(1-blend)*LINE_HEIGHT*PAPER_H/HEIGHT;
                liftOff=.017f*4*u*(1-u);
            }else{
                stroke=(float)Math.sin((character+progress)*Math.PI*2);
                y+=stroke*.00145f;
                contactX=x;contactY=y;
            }
        }
        float reach=(float)approach;
        if(!writing && direction!=0) {
            // Keep the pencil clear of the turning sheet.
            liftOff=.03f*(float)Math.sin(turnTime/TURN_SECONDS*Math.PI);
        }
        float hidden=(float)((1-lift)*(1-lift));
        Vector3f target=paper.transformPosition(new Vector3f(x,y,.0012f+liftOff));
        var rest=new Vector3f(.114f+(float)(stride*Math.sin(phase)*.013-lagX*.2),
            -.187f+(float)(stride*Math.sin(phase*2)*.009+lagY*.2)-hidden*.47f,-.454f);
        rest.lerp(target,reach);
        rest.z+=.049f*4*reach*(1-reach)+(direction!=0?liftOff:0);
        rest.y+=.037f*4*reach*(1-reach);
        var orientation=paper.getNormalizedRotation(new org.joml.Quaternionf());
        var idle=new org.joml.Quaternionf().rotateZ(.53f+(float)(stride*.06*Math.sin(phase))).rotateY(-.12f);
        return new Matrix4f().translation(rest).rotate(idle.slerp(orientation,reach))
            .rotateZ(reach*(.012f*stroke-.94f*x)).rotateX(.014f*stroke);
    }

    private void drawBoard(Matrix4f vp, Matrix4f board) {
        part(vp, box, board, 0, 0, 0, .262f, .334f, .023f, .285f, .212f, .14f);
        part(vp, box, board, 0, -.006f, .013f, PAPER_W + .003f, PAPER_H + .003f, .004f, .71f, .68f, .56f);
        for (int side : new int[]{-1, 1}) {
            part(vp, box, board, side * .119f, -.152f, .002f, .021f, .029f, .028f, .202f, .161f, .121f);
            part(vp, box, board, side * .119f, .154f, .002f, .021f, .024f, .028f, .202f, .161f, .121f);
        }
        part(vp, box, board, 0, .151f, .026f, .114f, .024f, .019f, .33f, .36f, .37f);
        part(vp, box, board, 0, .140f, .032f, .094f, .012f, .009f, .59f, .61f, .61f);
        part(vp, box, board, 0, .157f, .036f, .053f, .016f, .006f, .49f, .51f, .51f);
        for (int side : new int[]{-1, 1}) {
            var rivet = new Matrix4f(board).translate(side * .044f, .153f, .038f)
                .rotateX((float)Math.PI / 2).scale(.008f, .005f, .008f);
            solid(vp, hexagon, rivet, .65f, .66f, .64f, false);
        }
    }

    private void drawPencil(Matrix4f vp, Matrix4f grip) {
        part(vp, taper, grip, 0, .004f, 0, .004f, .008f, .004f, .21f, .19f, .16f);
        part(vp, taper, grip, 0, .018f, 0, .008f, .022f, .008f, .79f, .58f, .35f);
        part(vp, hexagon, grip, 0, .087f, 0, .008f, .119f, .008f, .78f, .40f, .09f);
        part(vp, hexagon, grip, 0, .151f, 0, .0086f, .013f, .0086f, .52f, .54f, .49f);
        part(vp, hexagon, grip, 0, .162f, 0, .0084f, .012f, .0084f, .64f, .29f, .22f);
    }

    private void part(Matrix4f vp, int geometry, Matrix4f base, float x, float y, float z,
                      float w, float h, float d, float r, float g, float b) {
        solid(vp, geometry, new Matrix4f(base).translate(x, y, z).scale(w, h, d), r, g, b, false);
    }

    private void solid(Matrix4f vp, int geometry, Matrix4f model, float r, float g, float b, boolean paper) {
        Lighting.matrix(program, "mvp", new Matrix4f(vp).mul(model));
        Lighting.matrix(program, "model", model);
        glUniform3f(glGetUniformLocation(program, "paint"), r, g, b);
        glUniform1i(glGetUniformLocation(program, "paper"), paper ? 1 : 0);
        glBindVertexArray(geometry);
        glDrawArrays(GL_TRIANGLES, 0, geometry == box ? 36 : 72);
    }

    private int cuboid() {
        var points = new Vector3f[8];
        for (int i = 0; i < points.length; i++)
            points[i] = new Vector3f((i & 4) == 0 ? -.5f : .5f, (i & 2) == 0 ? -.5f : .5f, (i & 1) == 0 ? -.5f : .5f);
        var vertices = new ArrayList<Float>();
        for (int[] face : Scene.F) {
            var a = points[face[0]];
            var n = new Vector3f(points[face[1]]).sub(a).cross(new Vector3f(points[face[3]]).sub(a)).normalize();
            if (n.dot(a) < 0) n.negate();
            for (int i : new int[]{0, 1, 2, 0, 2, 3}) {
                var point = points[face[i]];
                vertex(vertices, point, n, n.z > .9f ? point.x + .5f : -1, .5f - point.y);
            }
        }
        return upload(vertices);
    }

    private int tube(float lowerRadius) {
        var vertices = new ArrayList<Float>();
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3, b = (i + 1) * Math.PI / 3;
            var topA = new Vector3f((float)Math.cos(a) * .5f, .5f, (float)Math.sin(a) * .5f);
            var topB = new Vector3f((float)Math.cos(b) * .5f, .5f, (float)Math.sin(b) * .5f);
            var lowA = new Vector3f(topA.x * lowerRadius, -.5f, topA.z * lowerRadius);
            var lowB = new Vector3f(topB.x * lowerRadius, -.5f, topB.z * lowerRadius);
            var n = new Vector3f(lowA).sub(topA).cross(new Vector3f(topB).sub(topA)).normalize();
            if (n.dot(topA) < 0) n.negate();
            for (var point : new Vector3f[]{topA, lowA, topB, topB, lowA, lowB}) vertex(vertices, point, n, -1, 0);
            for (var point : new Vector3f[]{topA, topB, new Vector3f(0, .5f, 0)})
                vertex(vertices, point, new Vector3f(0, 1, 0), -1, 0);
            for (var point : new Vector3f[]{lowA, lowB, new Vector3f(0, -.5f, 0)})
                vertex(vertices, point, new Vector3f(0, -1, 0), -1, 0);
        }
        return upload(vertices);
    }

    private static void vertex(List<Float> vertices, Vector3f p, Vector3f n, float u, float v) {
        for (float a : new float[]{p.x, p.y, p.z, n.x, n.y, n.z, u, v}) vertices.add(a);
    }

    private int upload(List<Float> vertices) {
        int vao = glGenVertexArrays(), vbo = glGenBuffers();
        buffers.add(vbo);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        try (var stack = MemoryStack.stackPush()) {
            var data = stack.mallocFloat(vertices.size());
            for (float value : vertices) data.put(value);
            data.flip();
            glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW);
        }
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 32, 0L);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 32, 12L);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, false, 32, 24L);
        return vao;
    }

    @Override
    public void close() {
        if(writingHand!=null)writingHand.mesh.close();
        if(supportingHand!=null)supportingHand.mesh.close();
        gloves.close();
        if (program == 0) return;
        for (int vbo : buffers) glDeleteBuffers(vbo);
        buffers.clear();
        glDeleteVertexArrays(box);
        glDeleteVertexArrays(taper);
        glDeleteVertexArrays(hexagon);
        glDeleteTextures(texture);
        glDeleteProgram(program);
        program = 0;
        dirty = true;
    }
}
