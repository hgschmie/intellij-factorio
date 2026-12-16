package de.softwareforge.factorio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.eclipse.lsp4j.debug.ContinueArguments;
import org.eclipse.lsp4j.debug.ContinuedEventArguments;
import org.eclipse.lsp4j.debug.DisconnectArguments;
import org.eclipse.lsp4j.debug.SetBreakpointsArguments;
import org.eclipse.lsp4j.debug.Source;
import org.eclipse.lsp4j.debug.SourceBreakpoint;
import org.eclipse.lsp4j.debug.StoppedEventArguments;
import org.eclipse.lsp4j.debug.TerminateArguments;
import org.eclipse.lsp4j.debug.services.IDebugProtocolServer;
import org.eclipse.lsp4j.jsonrpc.messages.Message;
import org.eclipse.lsp4j.jsonrpc.messages.NotificationMessage;
import org.eclipse.lsp4j.jsonrpc.messages.RequestMessage;

/** Coordinates graceful DAP shutdown with bounded failure recovery. */
final class FactorioDapShutdown {
    private final Supplier<IDebugProtocolServer> server;
    private final BooleanSupplier supportsTerminate;
    private final Runnable stopAdapter;
    private final CompletableFuture<Void> ended = new CompletableFuture<>();
    private final Map<String, Source> breakpointSources = new HashMap<>();
    private Integer pausedThread;
    private boolean stopping;
    private boolean disconnecting;
    private boolean finished;

    FactorioDapShutdown(Supplier<IDebugProtocolServer> server, BooleanSupplier supportsTerminate, Runnable stopAdapter) {
        this.server = server;
        this.supportsTerminate = supportsTerminate;
        this.stopAdapter = stopAdapter;
    }

    /** Track only the adapter's own breakpoints and pause state, independent of IDE teardown. */
    void observe(Message message) {
        if (message instanceof RequestMessage request && request.getParams() instanceof SetBreakpointsArguments args) {
            trackBreakpoints(args);
        } else if (message instanceof NotificationMessage event) {
            if (event.getParams() instanceof StoppedEventArguments stop) stopped(stop);
            if (event.getParams() instanceof ContinuedEventArguments resume) continued(resume);
        }
    }

    private synchronized void trackBreakpoints(SetBreakpointsArguments args) {
        var source = args.getSource();
        if (stopping || source == null || source.getPath() == null) return;
        if (args.getBreakpoints() == null || args.getBreakpoints().length == 0) {
            breakpointSources.remove(source.getPath());
        } else {
            breakpointSources.put(source.getPath(), source);
        }
    }

    private synchronized void stopped(StoppedEventArguments event) {
        pausedThread = event.getThreadId();
    }

    private synchronized void continued(ContinuedEventArguments event) {
        if (!Boolean.FALSE.equals(event.getAllThreadsContinued()) ||
                (pausedThread != null && pausedThread == event.getThreadId())) {
            pausedThread = null;
        }
    }

    synchronized void stop() {
        // IntelliJ may call both the process handler and DAPClient for the same Stop.
        if (stopping || disconnecting || finished) return;
        stopping = true;
        var target = server.get();
        if (target == null) { stopAdapter.run(); return; }
        if (!supportsTerminate.getAsBoolean()) { disconnect(false); return; }
        if (pausedThread == null) { terminate(target); return; }
        // Since 2.1.22 Factorio can hang joining its adapter if terminated while paused.
        // https://forums.factorio.com/viewtopic.php?t=137219
        clearSessionBreakpoints(target).whenComplete((ignored, failure) -> resumeThenTerminate(target));
    }

    // An on_tick breakpoint can fire again between continue and terminate. Clear only
    // the game's copies in this dying session, leaving IntelliJ's breakpoints intact.
    private CompletableFuture<Void> clearSessionBreakpoints(IDebugProtocolServer target) {
        var pending = new ArrayList<CompletableFuture<?>>();
        for (var source : breakpointSources.values()) {
            var clear = new SetBreakpointsArguments();
            clear.setSource(source);
            clear.setBreakpoints(new SourceBreakpoint[0]);
            try {
                pending.add(target.setBreakpoints(clear));
            } catch (RuntimeException failure) {
                // Clearing is best effort. Still try to resume and terminate.
                break;
            }
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).orTimeout(1, TimeUnit.SECONDS);
    }

    private synchronized void resumeThenTerminate(IDebugProtocolServer target) {
        if (disconnecting || finished) return;
        if (pausedThread != null) {
            var resume = new ContinueArguments();
            resume.setThreadId(pausedThread);
            try {
                // Act on the response without waiting for the continued event to limit extra ticks.
                // A failed or unanswered continue must not prevent the normal Stop sequence.
                target.continue_(resume).orTimeout(1, TimeUnit.SECONDS)
                        .whenComplete((ignored, failure) -> terminate(target));
                return;
            } catch (RuntimeException failure) {
                // The transport can also reject the request synchronously.
            }
        }
        terminate(target);
    }

    private synchronized void terminate(IDebugProtocolServer target) {
        if (disconnecting || finished) return;
        var args = new TerminateArguments();
        args.setRestart(false);
        try {
            target.terminate(args).whenCompleteAsync((ignored, failure) -> {
                if (failure != null) disconnect(false);
            });
        } catch (RuntimeException failure) { disconnect(false); }
        // A terminate response only acknowledges the request. Keep reading until the
        // terminated event (or process exit), including while paused at a breakpoint.
        ended.orTimeout(5, TimeUnit.SECONDS).whenCompleteAsync((ignored, failure) -> {
            if (failure != null) disconnect(false);
        });
    }

    synchronized void terminated(boolean restarting) {
        ended.complete(null);
        disconnect(restarting);
    }

    private synchronized void disconnect(boolean restarting) {
        if (disconnecting || finished) return;
        disconnecting = true;
        var target = server.get();
        if (target == null) { stopAdapter.run(); return; }
        var args = new DisconnectArguments();
        args.setRestart(restarting);
        // Like VS Code, omit terminateDebuggee: Factorio does not advertise
        // supportTerminateDebuggee. This is a launch session, not an attachment.
        try {
            target.disconnect(args).orTimeout(2, TimeUnit.SECONDS)
                    .whenCompleteAsync((ignored, failure) -> stopAdapter.run());
        } catch (RuntimeException failure) { stopAdapter.run(); }
    }

    synchronized void exited() {
        finished = true;
        ended.complete(null);
    }
}
