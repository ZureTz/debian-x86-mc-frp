# Chat Typing Indicator (`chat-typing-indicator` 1.0.0)

Lightweight dual-side multiplayer `"<Player> 正在输入..."` indicator for **Minecraft Java Edition 26.4.1 (Fabric)**.

## Highlights

- **Optional Handshake Protocol (`environment: "*"`)**:
  - Uses `ServerPlayNetworking.canSend` / `ClientPlayNetworking.canSend` on custom channels `chat_typing_indicator:typing` (C2S) and `chat_typing_indicator:state` (S2C), so un-updated transitional clients can join without getting kicked.
- **Strict Privacy & Auth Protection**:
  - Blank inputs and any draft starting with `/` (including leading spaces + `/`, such as `/login`, `/register`, `/msg`, `/tp`) **never** emit typing packets and immediately clear any prior typing indicator.
  - Server rejects typing updates from unauthenticated **EasyAuth** sessions (`PlayerAuth.easyAuth$isAuthenticated() == false`) and **Carpet** fake players (`carpet.patches.EntityPlayerMPFake`).
  - Typing state clears immediately on `ServerMessageEvents.CHAT_MESSAGE`, `DISCONNECT`, closing `ChatScreen`, or after `6.5s` server TTL expiry (`5.0s` client keystroke idle timeout with `2.0s` keepalive heartbeats).
- **Rich Ecosystem Integration**:
  - **Styled Nicknames (`1.15.0+26.4`)**: Preserves colored/gradient/bold nickname spans from `ServerPlayer.getDisplayName()`.
  - **Chat Heads (`1.3.5-fabric-26.4`)**: Renders 8×8 player skin heads next to the indicator pill when installed (`✎` fallback when absent), with non-jittering width measurement while `.` / `..` / `...` animate.
  - **All 3 Input Surfaces Supported**:
    1. Standard keyboard `ChatScreen` (auto-relocates to top-left while typing `/` commands so Brigadier command suggestions are never covered);
    2. **Controlify** gamepad virtual keyboard (`KeyboardOverlayScreen` wrapping `ChatScreen`);
    3. **LAN Mobile Web Input** (`controller-qol-compat >= 1.6.4` cross-mod bridge: typing on the phone broadcasts `"正在输入..."` in-game, and the phone web UI also displays who is typing).

## Build & Unit Tests

```bash
./build.sh
```

Output JAR: `build/chat-typing-indicator-1.0.0.jar` (contains zero compile-time stub classes).
