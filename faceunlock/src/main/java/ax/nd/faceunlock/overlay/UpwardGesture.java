package ax.nd.faceunlock.overlay;

/** Only a deliberate one-finger upward stroke, measured in dp, on our own button. */
public final class UpwardGesture {
    private int pointer = -1;
    private long down;
    private float x, y;

    public boolean begin(int id, long at, float x, float y) {
        cancel();
        if (id < 0 || at < 0 || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        pointer = id;
        down = at;
        this.x = x;
        this.y = y;
        return true;
    }

    public boolean update(int id, long at, float x, float y, boolean up) {
        float rise = this.y - y;
        float dx = Math.abs(this.x - x);
        long ms = at - down;
        if (pointer < 0 || id != pointer || at < down || ms > 1500 || rise < -12 ||
                !Float.isFinite(rise) || !Float.isFinite(dx) || dx > Math.max(28, rise)) {
            cancel();
            return false;
        }
        if (!up) return false;
        cancel();
        return ms >= 40 && rise >= 42 && rise > dx * 1.4f;
    }

    public void cancel() { pointer = -1; }
}
