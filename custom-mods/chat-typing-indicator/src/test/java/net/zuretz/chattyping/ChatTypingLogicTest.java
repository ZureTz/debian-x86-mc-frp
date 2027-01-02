package net.zuretz.chattyping;

import java.util.List;
import java.util.UUID;

public final class ChatTypingLogicTest {
    public static void main(String[] args) {
        testPrivacyCommandSuppression();
        testClientTypingEmitterLifecycleAndPhoneInput();
        testServerTrackerOrderingExpiryAndDiff();
        testSummaryFormatting();
        System.out.println("ChatTypingLogicTest: ALL PASSED");
    }

    private static void testPrivacyCommandSuppression() {
        assertTrue(!ChatTypingLogic.isPublicChatDraft(null), "null not typing");
        assertTrue(!ChatTypingLogic.isPublicChatDraft(""), "empty not typing");
        assertTrue(!ChatTypingLogic.isPublicChatDraft("   "), "whitespace not typing");
        assertTrue(!ChatTypingLogic.isPublicChatDraft("/"), "slash not typing");
        assertTrue(!ChatTypingLogic.isPublicChatDraft("/login secret123"), "/login never leaks");
        assertTrue(!ChatTypingLogic.isPublicChatDraft("  /msg Alex hi"), "leading space + /command never leaks");
        assertTrue(ChatTypingLogic.isPublicChatDraft("你好"), "Chinese text triggers typing");
        assertTrue(ChatTypingLogic.isPublicChatDraft("hello / world"), "mid-message slash triggers typing");
    }

    private static void testClientTypingEmitterLifecycleAndPhoneInput() {
        ChatTypingLogic.ClientTypingEmitter em = new ChatTypingLogic.ClientTypingEmitter();

        // 1. Opening empty chat screen -> no packet
        assertEq(null, em.updateTick(true, "", 1000L), "empty chat screen emits nothing");

        // 2. Typing /command -> no packet
        assertEq(null, em.updateTick(true, "/tp 100 64 100", 1200L), "/command emits nothing");

        // 3. Typing normal chat -> emits TRUE once, then throttled until heartbeat interval (2000ms)
        assertEq(Boolean.TRUE, em.updateTick(true, "大家", 2000L), "first chat char emits TRUE");
        assertEq(null, em.updateTick(true, "大家好", 2500L), "within 2s heartbeat emits null");
        assertEq(Boolean.TRUE, em.updateTick(true, "大家好！", 4100L), "after 2s heartbeat emits TRUE");

        // 4. Switching text to /command -> immediately emits FALSE!
        assertEq(Boolean.FALSE, em.updateTick(true, "/login abc", 4300L), "switching to /command immediately clears");

        // 5. Idle timeout after 5s without further edits -> emits heartbeats while active, then FALSE after >5s
        assertEq(Boolean.TRUE, em.updateTick(true, "等我一下", 5000L), "resume typing emits TRUE");
        assertEq(Boolean.TRUE, em.updateTick(true, "等我一下", 7000L), "2s heartbeat while paused <5s");
        assertEq(Boolean.TRUE, em.updateTick(true, "等我一下", 9000L), "4s heartbeat while paused <5s");
        assertEq(null, em.updateTick(true, "等我一下", 9900L), "4.9s idle throttled within heartbeat window");
        assertEq(Boolean.FALSE, em.updateTick(true, "等我一下", 10_100L), ">5s idle emits FALSE");

        // 6. Phone Web Input typing while in-game ChatScreen is CLOSED!
        em.onExternalEdit("手机语音输入中", 20_000L);
        assertEq(Boolean.TRUE, em.updateTick(false, "", 20_050L), "phone chat sync emits TRUE while ChatScreen closed");
        em.onExternalCleared();
        assertEq(Boolean.FALSE, em.updateTick(false, "", 20_100L), "phone chat submit immediately emits FALSE");
    }

    private static void testServerTrackerOrderingExpiryAndDiff() {
        ChatTypingLogic.ServerTypingTracker tr = new ChatTypingLogic.ServerTypingTracker();
        UUID u1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID u2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var e1 = new ChatTypingLogic.TypingPlayerEntry(u1, "Trozure", List.of());
        var e2 = new ChatTypingLogic.TypingPlayerEntry(u2, "Alex", List.of());

        assertTrue(tr.updatePlayer(e1, true, 1000L), "adding u1 changes state");
        assertTrue(!tr.updatePlayer(e1, true, 2500L), "heartbeat with identical name does not rebroadcast");
        assertTrue(tr.updatePlayer(e2, true, 3000L), "adding u2 changes state");

        List<ChatTypingLogic.TypingPlayerEntry> snap = tr.snapshot();
        assertEq(2, snap.size(), "2 active typers");
        assertEq("Trozure", snap.get(0).plainName(), "u1 ordered first");
        assertEq("Alex", snap.get(1).plainName(), "u2 ordered second");

        // Expiry: u1 refreshed at 2500 -> expires at 9000; u2 at 3000 -> expires at 9500
        assertTrue(!tr.pruneExpired(8900L), "nothing expired at 8900");
        assertTrue(tr.pruneExpired(9100L), "u1 expired at 9100");
        assertEq(1, tr.snapshot().size(), "only u2 remains");
        assertTrue(tr.removePlayer(u2), "u2 removed on chat/disconnect");
        assertTrue(tr.isEmpty(), "tracker empty");
    }

    private static void testSummaryFormatting() {
        assertEq("Trozure 正在输入.", ChatTypingLogic.formatPlainSummary(List.of("Trozure"), 0L), "1 player");
        assertEq("Trozure、Alex 正在输入..", ChatTypingLogic.formatPlainSummary(List.of("Trozure", "Alex"), 350L), "2 players");
        assertEq("Trozure、Alex 等 3 人正在输入...",
                ChatTypingLogic.formatPlainSummary(List.of("Trozure", "Alex", "Steve"), 700L), "3 players");
    }

    private static void assertEq(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }
}
