package com.sirin.hk3gtl.common.capability;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public final class Hk3EnergyTick {
    private enum State { OPEN, REFUNDING, REFUNDED, COMMITTED }
    private State state = State.OPEN;
    private ArrayDeque<Runnable> refunds;
    private List<Runnable> receipts;
    private RuntimeException failure;
    private boolean finishing;
    private boolean checkpointPending;
    private final java.util.function.Consumer<List<Runnable>> checkpoint;

    public Hk3EnergyTick() { this(pending -> {}); }
    public Hk3EnergyTick(java.util.function.Consumer<List<Runnable>> checkpoint) {
        this.checkpoint = java.util.Objects.requireNonNull(checkpoint);
    }

    public static Hk3EnergyTick refunding(List<Runnable> pending,
                                         java.util.function.Consumer<List<Runnable>> checkpoint) {
        var tick = new Hk3EnergyTick(checkpoint);
        if (!pending.isEmpty()) {
            tick.refunds = new ArrayDeque<>(pending);
        }
        tick.state = State.REFUNDING;
        return tick;
    }

    public void requireOpen() {
        if (state != State.OPEN) throw new IllegalStateException("能源工作票据已封账");
    }

    public void undoWith(Runnable refund) {
        requireOpen();
        if (refunds == null) refunds = new ArrayDeque<>(4);
        refunds.push(java.util.Objects.requireNonNull(refund));
    }
    public void onCommit(Runnable receipt) {
        requireOpen();
        if (receipts == null) receipts = new ArrayList<>(4);
        receipts.add(java.util.Objects.requireNonNull(receipt));
    }
    public boolean settled() { return terminal() && !checkpointPending; }
    private boolean terminal() { return state == State.REFUNDED || state == State.COMMITTED; }
    public RuntimeException failure() { return failure; }

    public void runWork(Runnable work, java.util.function.BooleanSupplier advanced) {
        requireOpen();
        try { work.run(); }
        finally { finish(advanced.getAsBoolean()); }
    }

    /** 只允许真实推进确认付款；没有推进时按逆序退款，失败保持原顺序等待重试。 */
    public boolean finish(boolean advanced) {
        if (settled()) return true;
        if (finishing) return false;
        finishing = true;
        try {
            failure = null;
            if (!terminal() && advanced) {
                requireOpen();
                state = State.COMMITTED;
                if (refunds != null) refunds.clear();
                if (receipts != null) {
                    for (int i = 0, n = receipts.size(); i < n; i++) {
                        try { receipts.get(i).run(); }
                        catch (RuntimeException problem) { if (failure == null) failure = problem; }
                    }
                    receipts.clear();
                }
            } else if (!terminal()) {
                state = State.REFUNDING;
                if (receipts != null) receipts.clear();
                if (refunds != null) {
                    while (!refunds.isEmpty()) {
                        try { refunds.peek().run(); }
                        catch (RuntimeException problem) { failure = problem; break; }
                        refunds.pop();
                    }
                }
                if (refunds == null || refunds.isEmpty()) state = State.REFUNDED;
            }
            checkpointPending = true;
            List<Runnable> pending = refunds == null || refunds.isEmpty() ? List.of() : List.copyOf(refunds);
            try { checkpoint.accept(pending); checkpointPending = false; }
            catch (RuntimeException problem) { failure = problem; }
            return settled();
        } finally {
            // 日志失败只补存剩余状态，不重新执行已经完成的退款。
            finishing = false;
        }
    }
}
