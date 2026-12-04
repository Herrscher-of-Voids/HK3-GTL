package com.sirin.hk3gtl.common.recipe.power;

import com.sirin.hk3gtl.common.capability.Hk3EnergyTick;
import com.sirin.hk3gtl.common.capability.Hk3RefundJournal;
import net.minecraft.nbt.CompoundTag;
import java.math.BigInteger;
import java.util.List;

/**
 * 多个现有能源缓冲仓的精确分摊和可重试退款，不覆盖仓室余额快照。
 */
public final class Hk3PortPayment {
    private Hk3PortPayment() {}
    public interface Port {
        BigInteger available();
        BigInteger power();
        BigInteger change(BigInteger delta);
        default CompoundTag refundTarget() { return null; }
        default Hk3RefundJournal.Action refund(BigInteger applied) { return new Refund(this, applied.negate()); }
    }
    public static final class ChangeFailure extends RuntimeException {
        private final BigInteger actual;
        public ChangeFailure(BigInteger actual, RuntimeException cause) { super(cause); this.actual = actual; }
    }
    public static BigInteger available(List<Port> ports) {
        BigInteger total = BigInteger.ZERO;
        for (int i = 0, n = ports.size(); i < n; i++) total = total.add(ports.get(i).available());
        return total;
    }
    public static BigInteger power(List<Port> ports) {
        BigInteger total = BigInteger.ZERO;
        for (int i = 0, n = ports.size(); i < n; i++) total = total.add(ports.get(i).power());
        return total;
    }
    public static BigInteger availablePower(List<Port> ports) {
        BigInteger total = BigInteger.ZERO;
        for (int i = 0, n = ports.size(); i < n; i++) {
            var port = ports.get(i);
            var usable = port.available().min(port.power());
            if (usable.signum() > 0) total = total.add(usable);
        }
        return total;
    }
    public static boolean pay(List<Port> ports, BigInteger cost, Hk3EnergyTick tick) {
        tick.requireOpen();
        if (cost.signum() <= 0 || availablePower(ports).compareTo(cost) < 0) return false;
        BigInteger left = cost;
        for (Port port : ports) {
            BigInteger take = left.min(port.available().min(port.power()).max(BigInteger.ZERO));
            if (take.signum() == 0) continue;
            BigInteger changed;
            boolean failed = false;
            try { changed = port.change(take.negate()); }
            catch (ChangeFailure problem) { changed = problem.actual; failed = true; }
            if (changed.signum() != 0) tick.undoWith(port.refund(changed));
            if (changed.signum() > 0 || changed.negate().compareTo(take) > 0)
                throw new IllegalStateException("能源仓返回非法实际改量");
            BigInteger paid = changed.negate();
            if (failed || !paid.equals(take)) return false;
            left = left.subtract(paid);
            if (left.signum() == 0) return true;
        }
        return false;
    }
    public static Runnable refund(Port port, BigInteger left) { return new Refund(port, left); }

    private static final class Refund implements Hk3RefundJournal.Action {
        private final Port port;
        private BigInteger left;
        private Refund(Port port, BigInteger paid) { this.port = port; this.left = paid; }
        @Override public CompoundTag snapshot() {
            var tag = new CompoundTag();
            var target = port.refundTarget();
            if (target == null) {
                tag.putString("Kind", "unsupported");
                tag.putString("Class", port.getClass().getName());
            } else {
                tag.putString("Kind", "port");
                tag.put("Target", target.copy());
                tag.putString("Left", left.toString());
            }
            return tag;
        }
        @Override public void run() {
            if (left.signum() == 0) return;
            BigInteger requested = left;
            BigInteger restored;
            boolean failed = false;
            try { restored = port.change(requested); }
            catch (ChangeFailure problem) { restored = problem.actual; failed = true; }
            left = left.subtract(restored);
            if (failed || (restored.signum() != 0 && restored.signum() != requested.signum())
                    || restored.abs().compareTo(requested.abs()) > 0)
                throw new IllegalStateException("能源仓返回非法退款改量");
            if (left.signum() != 0) throw new IllegalStateException("能源仓退款容量不足，保持暂停等待重试");
        }
    }
}
