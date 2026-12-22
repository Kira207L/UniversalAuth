import ax.nd.faceunlock.overlay.CapsuleGeometry;
import ax.nd.faceunlock.overlay.Spring;
import ax.nd.faceunlock.overlay.BezelMotion;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;

/** Two simulated outcomes for desktop inspection. Outputs raw BGR frames, 1080x480 at 60 Hz. */
public final class MotionPreview {
    public static void main(String[] args) throws Exception {
        for (boolean success : new boolean[]{true, false}) {
            BezelMotion edge = new BezelMotion();
            Spring morph = new Spring(.30f, .83f, 0);
            Spring lift = new Spring(.26f, .66f, 0);
            Spring turn = new Spring(.34f, .76f, 0);
            Spring pulse = new Spring(.50f, 1, 0);
            Spring stretch = new Spring(.27f, .49f, 0);
            Spring shake = new Spring(.115f, .11f, 0);
            Spring[] springs = {morph, lift, turn, pulse, stretch, shake};
            BufferedImage image = new BufferedImage(1080, 480, BufferedImage.TYPE_3BYTE_BGR);
            int retract = success ? 92 : 100;
            for (int i = 0; i < 162; ++i) {
                if (i == 5) edge.show();
                if (i == 62) {
                    morph.setTarget(1);
                    if (success) { morph.kick(3.2f); stretch.kick(-2); }
                    else lift.setTarget(.10f);
                }
                if (success) {
                    if (i == 72) {
                        lift.setTarget(.41f); lift.kick(3); stretch.kick(4);
                        turn.setTarget(1); turn.kick(3.5f); pulse.setTarget(1);
                    }
                    if (i == 82) { lift.setTarget(.26f); stretch.kick(-2); }
                } else {
                    if (i == 73) { shake.kick(65); stretch.kick(-7); }
                    if (i == 78) lift.setTarget(0);
                }
                if (i == retract) edge.retract();
                edge.step(1f / 60);
                for (Spring spring : springs) spring.step(1f / 60);
                CapsulePreview.State s = new CapsulePreview.State();
                s.p = edge.depth();
                s.spread = edge.spread();
                s.lock = CapsulePreview.clamp(morph.get());
                s.inset = .02f + .12f * CapsuleGeometry.smoothstep(26, 48, i);
                s.sweep = .8f * (float) Math.sin(i * Math.PI / 37.5);
                s.breath = .012f * (float) Math.sin(i * .065f) + .006f * (float) Math.sin(i * .105f);
                s.shake = shake.get();
                s.stretch = stretch.get();
                s.lift = lift.get();
                s.swing = turn.get() * 168;
                s.turn = -3f * Math.max(-1, Math.min(1, turn.velocity()));
                s.pulse = pulse.get() > .01f && pulse.get() < .995f ? pulse.get() : -1;
                Graphics2D g = image.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.scale(1.8, 1.8);
                CapsulePreview.drawTile(g, 0, 0, 600, 267, true, 0, s);
                g.dispose();
                System.out.write(((DataBufferByte) image.getRaster().getDataBuffer()).getData());
            }
        }
        System.out.flush();
    }
}
