import ax.nd.faceunlock.overlay.CapsuleGeometry;
import ax.nd.faceunlock.overlay.Spring;
import ax.nd.faceunlock.overlay.UnlockMotion;
import ax.nd.faceunlock.overlay.BezelMotion;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;

/** Raw BGR frames at 60 Hz. Optional "side" or "swipe" uses the Tab A7 portrait edge. */
public final class MotionPreview {
    public static void main(String[] args) throws Exception {
        boolean swipe = args.length > 0 && args[0].equals("swipe");
        boolean side = swipe || (args.length > 0 && args[0].equals("side"));
        for (boolean success : new boolean[]{true, false}) {
            BezelMotion edge = new BezelMotion();
            UnlockMotion lock = new UnlockMotion(args.length > 1 && args[1].equals("15")
                    ? UnlockMotion.PULSE : UnlockMotion.CLASSIC);
            Spring shake = new Spring(.115f, .11f, 0);
            BufferedImage image = new BufferedImage(side ? 480 : 1080, side ? 1080 : 480,
                    BufferedImage.TYPE_3BYTE_BGR);
            int match = 62, gesture = match + 126, deadline = match + 300;
            int end = !swipe ? 162 : (success ? gesture + 95 : deadline + 48);
            for (int i = 0; i < end; ++i) {
                if (i == 5) edge.show();
                if (i == match) {
                    if (swipe || success) lock.prepare();
                    else { lock.morph.setTarget(1); lock.lift.setTarget(.10f); }
                }
                // Simulate the 1.14 reference preview's response, 10 frames after matching.
                if (!swipe && success && i == match + 10) lock.start((i-5)/60f, false);
                if (swipe) {
                    if (success && i == gesture) lock.start((i-5)/60f, false);
                    if (!success && i == deadline) edge.retract();
                } else if (!success) {
                    if (i == 73) { shake.kick(65); lock.stretch.kick(-7); }
                    if (i == 78) lock.lift.setTarget(0);
                    if (i == 100) edge.retract();
                }
                for (int sub=0; sub<2; sub++) {
                    edge.step(1f/120);
                    if (lock.step(1f/120)) edge.retract();
                    shake.step(1f/120);
                }
                CapsulePreview.State s = new CapsulePreview.State();
                s.p = edge.depth();
                s.spread = edge.spread();
                s.lock = CapsulePreview.clamp(lock.morph.get());
                s.inset = .02f + .12f * CapsuleGeometry.smoothstep(26, 48, i);
                s.sweep = .8f * (float) Math.sin(i * Math.PI / 37.5);
                s.breath = .012f * (float) Math.sin(i * .065f) + .006f * (float) Math.sin(i * .105f);
                if (swipe && i >= match && i < (success ? gesture : deadline)) {
                    s.remaining = (deadline - i) / 300f;
                    s.wave = (float)Math.sin((1 - s.remaining) * 10 * Math.PI);
                    s.breath += s.wave * .045f;
                }
                s.shake = shake.get();
                s.stretch = lock.stretch.get();
                s.lift = lock.lift.get();
                s.swing = lock.turn.get() * 168;
                s.turn = -3f * Math.max(-1, Math.min(1, lock.turn.velocity()));
                s.pulse = lock.pulse.get() > .01f && lock.pulse.get() < .995f ? lock.pulse.get() : -1;
                Graphics2D g = image.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.scale(1.8, 1.8);
                CapsulePreview.drawTile(g, 0, 0, side ? 267 : 600, side ? 600 : 267, !swipe,
                        side ? CapsuleGeometry.EDGE_RIGHT : CapsuleGeometry.EDGE_TOP, s);
                g.dispose();
                System.out.write(((DataBufferByte) image.getRaster().getDataBuffer()).getData());
            }
        }
        System.out.flush();
    }
}
