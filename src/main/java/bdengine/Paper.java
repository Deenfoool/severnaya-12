package bdengine;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;
import static org.lwjgl.opengl.GL33C.*;

final class Paper implements AutoCloseable {
    private static final int WIDTH = 448, HEIGHT = 576, MARGIN = 40;
    private static final float ASPECT = (float)WIDTH / HEIGHT;
    private static final float HAND_HEIGHT = .375f, HAND_WIDTH = HAND_HEIGHT * ASPECT;
    private static final double TURN_SECONDS = .32;
    private static final Font BODY = new Font(Font.SERIF, Font.PLAIN, 25);
    private static final Font TITLE = BODY.deriveFont(Font.BOLD, 31);

    private record Document(String title, String room, List<String> pages) {}
    private record PageKey(String id, int number) {}
    private record Surface(Scene.Group group, List<Matrix4f> faces) {}

    private final Scene scene;
    private final Carry gloves;
    private final Map<String, Document> documents = new HashMap<>();
    private final Map<PageKey, Integer> textures = new HashMap<>();
    private final Map<Scene.Part, Surface> surfaces = new IdentityHashMap<>();
    private boolean catalogRead, active;
    private double lift, turn;
    private int page, nextPage;
    private String current;
    private Scene.Part source;
    private int shader, vao, matrix, bend, mode, ink;

    Paper(Scene scene) {
        this.scene = scene;
        gloves = new Carry(scene);
    }

    boolean active() {
        return active;
    }

    boolean drawing() {
        return active || lift > 0;
    }

    void open(String id) { open(id,null); }

    void open(String id, Scene.Part part) {
        if (id == null || id.isBlank() || "desktop".equals(id)) return;
        loadCatalog();
        if (!id.equals(current) || !active) {
            current = id;
            page = nextPage = 0;
            turn = 0;
        }
        source = id.equals(scene.papers.get(part)) ? part : null;
        active = true;
    }

    void hide() {
        active = false;
    }

    void update(double dt) {
        lift = Math.max(0, Math.min(1, lift + dt * (active ? 4.5 : -5.0)));
        if (turn <= 0) return;
        turn = Math.max(0, turn - dt);
        if (turn <= TURN_SECONDS / 2) page = nextPage;
    }

    void scroll(double delta) {
        if (!active || delta == 0) return;
        int target = Math.max(0, Math.min(document(current).pages.size() - 1, nextPage + (delta < 0 ? 1 : -1)));
        if (target == nextPage) return;
        nextPage = target;
        turn = TURN_SECONDS;
    }

    private InputStream catalog() throws IOException {
        var bundled = Paper.class.getResourceAsStream("/assets/bdengine/documents.json");
        if (bundled != null) return bundled;
        for (Path dir = Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath(); dir != null; dir = dir.getParent()) {
            for (String file : new String[]{"polus90/documents.json", "sources/mods/Polus90/documents.json"}) {
                Path candidate = dir.resolve(file);
                if (Files.isRegularFile(candidate)) return Files.newInputStream(candidate);
            }
        }
        return null;
    }

    private void loadCatalog() {
        if (catalogRead) return;
        catalogRead = true;
        try (var source = catalog()) {
            if (source == null) return;
            try (var reader = new InputStreamReader(source, StandardCharsets.UTF_8)) {
                var entries = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("documents");
                for (var entry : entries.entrySet()) {
                    var value = entry.getValue().getAsJsonObject();
                    var pages = new ArrayList<String>();
                    for (JsonElement paragraph : value.getAsJsonArray("pages")) pages.add(paragraph.getAsString());
                    if (pages.isEmpty()) continue;
                    documents.put(entry.getKey(), new Document(value.get("title").getAsString(),
                        value.get("room").getAsString(), List.copyOf(pages)));
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("S12 paper catalog: " + e.getMessage());
        }
    }

    private Document document(String id) {
        var doc = documents.get(id);
        if (doc != null) return doc;
        return new Document(id.replace('_', ' '), "", List.of("Текст документа недоступен."));
    }

    private void initialize() {
        if (shader != 0) return;
        shader = Lighting.program("""
            #version 330 core
            uniform mat4 mvp;
            uniform float bend;
            out vec2 uv;
            void main(){
                const vec2 quad[6]=vec2[](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));
                vec2 p=quad[gl_VertexID%6];
                p.x=(p.x+float(gl_VertexID/6))/12.;
                uv=vec2(p.x,1.-p.y);
                float curl=bend*(.35*sin(p.x*3.141593)+p.x*p.x*.6)*(.6+.4*p.y);
                gl_Position=mvp*vec4(p-.5,curl,1.);
            }
            """, """
            #version 330 core
            uniform sampler2D ink;
            uniform int hand;
            in vec2 uv;
            out vec4 color;
            void main(){
                float coverage=texture(ink,uv).r;
                if(hand==0){
                    if(coverage<.012)discard;
                    color=vec4(.13,.105,.08,coverage*.91);
                }else{
                    float grain=fract(sin(dot(floor(uv*vec2(448.,576.)),vec2(12.9898,78.233)))*43758.5453)-.5;
                    vec3 stock=vec3(.895,.853,.733) + .032*grain;
                    stock *= .975+.025*sin(uv.x*3.141593);
                    if(!gl_FrontFacing)coverage=0.;
                    color=vec4(mix(stock,vec3(.12,.106,.08),coverage),1.);
                }
            }
            """);
        matrix = glGetUniformLocation(shader, "mvp");
        ink = glGetUniformLocation(shader, "ink");
        bend = glGetUniformLocation(shader, "bend");
        mode = glGetUniformLocation(shader, "hand");
        vao = glGenVertexArrays();
    }

    private void print(Graphics2D g, String text, Font font, float top, float spacing) {
        if (text.isBlank()) return;
        var attributed = new AttributedString(text);
        attributed.addAttribute(TextAttribute.FONT, font);
        var lines = new LineBreakMeasurer(attributed.getIterator(), g.getFontRenderContext());
        while (lines.getPosition() < text.length()) {
            var line = lines.nextLayout(WIDTH - MARGIN * 2);
            top += line.getAscent();
            line.draw(g, MARGIN, top);
            top += line.getDescent() + line.getLeading() + spacing;
        }
    }

    private int texture(String id, int number) {
        var key = new PageKey(id, number);
        var loaded = textures.get(key);
        if (loaded != null) return loaded;

        Document doc = document(id);
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.setFont(BODY.deriveFont(17f));
            g.drawString(doc.room.isBlank() ? "СЕВЕРНАЯ — 12" : doc.room, MARGIN, 53);
            g.fillRect(MARGIN, 70, WIDTH - 2 * MARGIN, 2);
            print(g, doc.title, TITLE, 89, 3);
            print(g, doc.pages.get(number), BODY, 183, 8);
            if (doc.pages.size() > 1) g.drawString((number + 1) + " / " + doc.pages.size(), WIDTH - MARGIN - 40, HEIGHT - 34);
        } finally {
            g.dispose();
        }
        var pixels = MemoryUtil.memAlloc(WIDTH * HEIGHT);
        int rowLength = glGetInteger(GL_UNPACK_ROW_LENGTH);
        int skipRows = glGetInteger(GL_UNPACK_SKIP_ROWS), skipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        int texture = glGenTextures();
        try {
            var raster = image.getRaster();
            for (int y = 0; y < HEIGHT; y++)
                for (int x = 0; x < WIDTH; x++) pixels.put((byte)raster.getSample(x, y, 0));
            pixels.flip();
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, WIDTH, HEIGHT, 0, GL_RED, GL_UNSIGNED_BYTE, pixels);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glGenerateMipmap(GL_TEXTURE_2D);
            textures.put(key, texture);
        } finally {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, rowLength);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, skipRows);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipPixels);
            MemoryUtil.memFree(pixels);
        }
        return texture;
    }

    private void refreshSurfaces() {
        surfaces.keySet().removeIf(part -> !scene.papers.containsKey(part));
        if (surfaces.size() == scene.papers.size()) return;
        for (var group : scene.groups) for (var part : group.parts) {
            if (scene.papers.containsKey(part)) surfaces.computeIfAbsent(part, key -> surface(group, key));
        }
    }

    private Surface surface(Scene.Group group, Scene.Part part) {
        var faces = new ArrayList<Matrix4f>();
        Vec3[] corners = part.corners();
        Vec3 center = part.box().getCenter();
        for (int[] face : Scene.F) {
            Vec3 p = corners[face[0]], q = corners[face[2]];
            Vec3 a = corners[face[1]].subtract(p), b = corners[face[3]].subtract(p);
            double wa = a.length(), wb = b.length();
            if (Math.min(wa, wb) < .10) continue;
            Vec3 middle = p.add(q).scale(.5);
            Vec3 n = a.cross(b).normalize();
            if (n.dot(middle.subtract(center)) < 0) n = n.scale(-1);
            Vec3 side=scene.inkSide.get(part);
            if(side!=null&&n.dot(side)<.99)continue;
            double thickness = Math.abs(n.dot(middle.subtract(center))) * 2;
            if (thickness > .12 || thickness > Math.min(wa, wb) * .32 || n.y < -.35) continue;
            boolean flat = n.y > .70;
            boolean upIsA = flat ? wa > wb : Math.abs(a.y / wa) > Math.abs(b.y / wb);
            Vec3 up = (upIsA ? a : b).normalize();
            double width = upIsA ? wb : wa, height = upIsA ? wa : wb;
            if (flat ? up.z > .1 || Math.abs(up.z) <= .1 && up.x < 0 : up.y < 0) up = up.scale(-1);
            Vec3 right = up.cross(n).normalize();
            float h = (float)(Math.min(height, width / ASPECT) * .94);
            var origin = middle.add(n.scale(.00025));
            faces.add(new Matrix4f().setColumn(0, column(right.scale(h * ASPECT), 0))
                .setColumn(1, column(up.scale(h), 0)).setColumn(2, column(n, 0)).setColumn(3, column(origin, 1)));
        }
        return new Surface(group, faces);
    }

    private static org.joml.Vector4f column(Vec3 v, float w) {
        return new org.joml.Vector4f((float)v.x, (float)v.y, (float)v.z, w);
    }

    void draw(int station, Matrix4f view, Matrix4f projection) {
        if (scene.papers.isEmpty() && !drawing()) return;
        loadCatalog();
        refreshSurfaces();
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE5);
        int oldTexture = glGetInteger(GL_TEXTURE_BINDING_2D), oldVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int oldVbo = glGetInteger(GL_ARRAY_BUFFER_BINDING), oldProgram = glGetInteger(GL_CURRENT_PROGRAM);
        boolean cull = glIsEnabled(GL_CULL_FACE), blend = glIsEnabled(GL_BLEND);
        boolean depthWrite = glGetBoolean(GL_DEPTH_WRITEMASK);
        int src = glGetInteger(GL_BLEND_SRC_RGB), dst = glGetInteger(GL_BLEND_DST_RGB);
        int srcA = glGetInteger(GL_BLEND_SRC_ALPHA), dstA = glGetInteger(GL_BLEND_DST_ALPHA);
        try {
            initialize();
            glUseProgram(shader);
            glUniform1i(ink, 5);
            glEnable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            glDepthMask(false);
            glUseProgram(station);
            glUniform1i(glGetUniformLocation(station,"sheet"),1);
            glUniform1i(glGetUniformLocation(station,"inkPage"),5);
            try { drawSurfaces(station,view,projection); }
            finally { glUniform1i(glGetUniformLocation(station,"sheet"),0); }
            if (lift > 0) {
                glDepthMask(true);
                glDisable(GL_CULL_FACE);
                glDisable(GL_BLEND);
                drawHeld(station, view, projection);
            }
        } finally {
            glDepthMask(depthWrite);
            if (blend) glEnable(GL_BLEND); else glDisable(GL_BLEND);
            glBlendFuncSeparate(src, dst, srcA, dstA);
            if (cull) glEnable(GL_CULL_FACE); else glDisable(GL_CULL_FACE);
            glBindTexture(GL_TEXTURE_2D, oldTexture);
            glActiveTexture(unit);
            glBindVertexArray(oldVao);
            glBindBuffer(GL_ARRAY_BUFFER, oldVbo);
            glUseProgram(oldProgram);
        }
    }

    private void drawSurfaces(int station,Matrix4f view, Matrix4f projection) {
        var vp = new Matrix4f(projection).mul(view);
        var eye = new Matrix4f(view).invert().getTranslation(new Vector3f());
        var frustum = new org.joml.FrustumIntersection(vp);
        glBindVertexArray(vao);
        for (var entry : surfaces.entrySet()) {
            if (entry.getKey()==source && drawing()) continue;
            var surface = entry.getValue();
            String id = scene.papers.get(entry.getKey());
            if (!documents.containsKey(id)) continue;
            var group = surface.group.model();
            for (var face : surface.faces) {
                var world = new Matrix4f(group).mul(face);
                var center = world.getTranslation(new Vector3f());
                if (center.distanceSquared(eye) > 225 || !frustum.testSphere(center, .75f)) continue;
                glBindTexture(GL_TEXTURE_2D,texture(id,0));
                Lighting.matrix(station,"model",world);
                glDrawArrays(GL_TRIANGLES,0,6);
            }
        }
    }

    private void drawHeld(int station, Matrix4f view, Matrix4f projection) {
        if (gloves.arm == null) {
            gloves.arm = new Scene.Group();
            gloves.glove(false);
            scene.bake(gloves.arm);
        }
        float hide = (float)((1 - lift) * (1 - lift));
        float aspect = projection.m11() / projection.m00();
        float retreat = Math.max(0, .28f / aspect - .25f);
        var vp = new Matrix4f().perspective(1.22f, aspect, .01f, 12);
        double t = turn <= 0 ? 0 : Math.sin(turn / TURN_SECONDS * Math.PI);
        var pose = new Matrix4f().translation(-.038f, -.012f - hide * .54f, -.406f - retreat)
            .rotateY(-.08f).rotateX(-.11f - hide * .35f).rotateZ(.025f + hide * .19f);
        if (source!=null && lift<1) {
            var surface=surfaces.get(source);
            if (surface!=null) {
                var origin=new Matrix4f(view).mul(surface.group.model()).transformPosition(source.box().getCenter().toVector3f());
                if (origin.z<-.1f) {
                    origin.x*=projection.m00()/vp.m00();
                    origin.y*=projection.m11()/vp.m11();
                    pose.setTranslation(origin.lerp(new Vector3f(-.038f,-.012f,-.406f-retreat),(float)MenuFilm.smooth(lift)));
                    pose.rotateX(-hide*.85f);
                }
            }
        }
        var hand = new Matrix4f(view).invert().mul(pose)
            .translate(-.151f, -.121f, -.015f).rotateZ(-.35f).scale(-.79f, .79f, .79f);
        glClear(GL_DEPTH_BUFFER_BIT);
        glUseProgram(station);
        int carry = glGetUniformLocation(station, "carry");
        glUniform1i(carry, 1);
        Lighting.matrix(station, "vp", new Matrix4f(vp).mul(view));
        gloves.render(station, gloves.arm, hand);
        glUniform1i(carry, 0);
        Lighting.matrix(station, "vp", new Matrix4f(projection).mul(view));

        pose.translate(-HAND_WIDTH / 2, 0, 0).rotateY((float)(t * .89))
            .translate(HAND_WIDTH / 2, 0, 0).scale(HAND_WIDTH, HAND_HEIGHT, 1);
        glUseProgram(shader);
        glUniform1i(mode, 1);
        glUniform1f(bend, (float)(.009 + .039 * t));
        drawSheet(new Matrix4f(vp).mul(pose), current, page);
    }

    private void drawSheet(Matrix4f transform, String id, int number) {
        glBindTexture(GL_TEXTURE_2D, texture(id, number));
        glBindVertexArray(vao);
        glUniformMatrix4fv(matrix, false, transform.get(new float[16]));
        glDrawArrays(GL_TRIANGLES, 0, 72);
    }

    @Override
    public void close() {
        gloves.close();
        for (int texture : textures.values()) glDeleteTextures(texture);
        textures.clear();
        if (vao != 0) glDeleteVertexArrays(vao);
        if (shader != 0) glDeleteProgram(shader);
        vao = shader = 0;
    }
}
