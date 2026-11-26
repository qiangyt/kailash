/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.relay;

import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * CDP rewrite policy for the chrome category
 * (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2 two-layer model +
 * event filtering, plan Task 9 (kailash/docs/superpowers/plans/2026-09-05-kailash-chrome-cdp.md)) —
 * all rewrite decisions of {@link CdpRelayHooks} are concentrated here; the relay engine executes
 * the decisions with zero chrome knowledge.
 *
 * <p><b>Layer 1: generic parameter sanitization</b> (runs first on every command): recursively
 * scans the params tree (objects + arrays, full depth) for fields whose key is {@code
 * browserContextId} or {@code userContext} (the latter e.g. the {@code partition.userContext}
 * nesting of {@code Storage.*}, same rule):
 *
 * <ul>
 *   <li>value (string) == this slot's contextId → the original value passes, proceed to layer 2;
 *   <li>value != this slot's contextId (including non-string values — those cannot be own) → REJECT
 *       {@code "browserContextId not owned by slot"};
 *   <li>value missing (no occurrence in the whole frame) or NullNode, and the method is in the
 *       INJECT set → PASS_WITH_REWRITE injecting this slot's contextId (with an occurrence, inject
 *       in place at the nested site; with the whole frame missing it, inject the top-level {@code
 *       browserContextId}). INJECT set (exact method-name match): {@code Target.createTarget},
 *       {@code Browser.grantPermissions}, {@code Browser.resetPermissions}, {@code
 *       Browser.setDownloadBehavior}, {@code Browser.setUserAgentOverride}, {@code
 *       Storage.getCookies}, {@code Storage.setCookies}, {@code Storage.clearCookies}; missing/null
 *       on non-INJECT methods is not injected (passed through as-is, chrome semantics handle it).
 * </ul>
 *
 * <p><b>Layer 2: command-level table</b> (after layer 1; only the listed commands get special
 * handling, everything else passes through):
 *
 * <table>
 *   <tr><th>method (root level)</th><th>decision</th></tr>
 *   <tr><td>{@code Target.setAutoAttach} (no sessionId)</td><td>SYNTHESIZE {@code {}} (the engine
 *       already handles own commands — consistent with the pipeline mechanism's double-layer
 *       coverage)</td></tr>
 *   <tr><td>{@code Target.setAutoAttach} (with sessionId)</td><td>pass through (session-level scope =
 *       this slot's child targets)</td></tr>
 *   <tr><td>{@code Target.createBrowserContext}</td><td>SYNTHESIZE {@code {"browserContextId": <own>}}
 *       (idempotent disguise — the client's {@code new_context()} keeps working while only one
 *       physical context exists, spec finding A)</td></tr>
 *   <tr><td>{@code Target.getBrowserContexts}</td><td>SYNTHESIZE {@code {"browserContexts": [<own>]}}</td></tr>
 *   <tr><td>{@code Target.disposeBrowserContext}</td><td>SYNTHESIZE {@code {}} (no-op success — the
 *       client's {@code ctx.close()} teardown must not blow up; the physical context lifecycle
 *       belongs to kailash and is disposed for real only at release)</td></tr>
 *   <tr><td>{@code Target.attachToBrowserTarget}</td><td>REJECT (attaching to the browser itself =
 *       breaking isolation)</td></tr>
 *   <tr><td>{@code Target.sendMessageToTarget}/{@code dispatchMessageFromTarget}</td><td>REJECT
 *       (legacy non-flat routing)</td></tr>
 *   <tr><td>{@code Browser.close}</td><td>SYNTHESIZE {@code {}} (never close the shared chrome; for
 *       SYNTHESIZE plus this method the pipeline sets {@code closeDownstreamAfterSend} and closes
 *       the downstream after sending)</td></tr>
 *   <tr><td>{@code Target.closeTarget}/{@code attachToTarget} (params.targetId)</td>
 *       <td>targetId in the allow set → PASS; not in it or missing (fail-closed) → REJECT</td></tr>
 *   <tr><td>{@code Target.getTargetInfo} (params.targetId)</td><td>targetId in the allow set → PASS;
 *       not in it → REJECT; <b>missing → PASS</b> (no argument = a query about the browser itself —
 *       type=browser, no browserContextId, read-only with no isolation surface; stock playwright
 *       {@code connect_over_cdp} sends this shape during connect (verified on 1.61), rejecting it
 *       would block the client connection entirely)</td></tr>
 *   <tr><td>{@code Target.getTargets}</td><td>pass through (response filtering by contextId belongs
 *       to the pipeline — methodOfPendingCommand routing)</td></tr>
 *   <tr><td>everything else</td><td>pass through</td></tr>
 * </table>
 *
 * <p><b>Event side</b> ({@code rewriteEvent}; payloads are never rewritten before FORWARD — the
 * chrome-native browserContextId is harmless to the own client):
 *
 * <ul>
 *   <li>{@code Target.targetCreated}/{@code targetDestroyed}/{@code targetInfoChanged}: {@code
 *       targetInfo.browserContextId == ctx} → FORWARD (targetCreated does not extend the allow set
 *       — the set is extended only at attachedToTarget, a pipeline mechanism); different or missing
 *       (fail-closed) → DROP;
 *   <li>{@code Target.attachedToTarget}: own → FORWARD (the pipeline mechanism additionally
 *       maintains the allow dual sets); foreign/missing → DROP (the pipeline additionally sends a
 *       detach — this layer's decision matches the mechanism's verdict, a double safety layer);
 *   <li>{@code Target.detachedFromTarget}: params.sessionId in the allowed session set → FORWARD
 *       (revocation belongs to the pipeline mechanism); otherwise → DROP;
 *   <li>all other events (sessionId routing fallback): frame sessionId in the allowed session set →
 *       FORWARD; not in it or no sessionId (fail-closed) → DROP (consistent with the pipeline
 *       whitelist fallback as a double layer).
 * </ul>
 *
 * <p>Stateless: all decision data comes from the read-only {@link SlotRewriteContext} (the allow
 * sets are maintained by the pipeline mechanism), and construction has zero dependencies —
 * registered through ServiceLoader via {@link ChromeCdpRelayHooksProvider}, shared by the engine
 * and the standalone cdp-relay host.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class ChromeCdpRewriter implements CdpRelayHooks {

  /** Layer 1 foreign-value rejection message (locked by the plan). */
  static final String REJECT_NOT_OWNED_CONTEXT = "browserContextId not owned by slot";

  /** Layer 2 target-domain unauthorized rejection message. */
  static final String REJECT_NOT_OWNED_TARGET = "targetId not owned by slot";

  private static final String KEY_BROWSER_CONTEXT_ID = "browserContextId";
  private static final String KEY_USER_CONTEXT = "userContext";
  private static final String FIELD_BROWSER_CONTEXTS = "browserContexts";
  private static final String FIELD_TARGET_INFO = "targetInfo";
  private static final String FIELD_TARGET_ID = "targetId";
  private static final String FIELD_SESSION_ID = "sessionId";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Layer 1 INJECT set (exact method-name match; the plan locks these eight methods). */
  private static final Set<String> INJECT_METHODS =
      Set.of(
          "Target.createTarget",
          "Browser.grantPermissions",
          "Browser.resetPermissions",
          "Browser.setDownloadBehavior",
          "Browser.setUserAgentOverride",
          "Storage.getCookies",
          "Storage.setCookies",
          "Storage.clearCookies");

  @Override
  public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
    CommandDecision sanitized = sanitizeContextParams(frame, ctx);
    if (sanitized != null) {
      return sanitized;
    }
    return commandDecision(frame, ctx);
  }

  @Override
  public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
    String method = frame.method();
    if (method == null) {
      return EventDecision.drop();
    }
    return switch (method) {

      case "Target.targetCreated",
          "Target.targetDestroyed",
          "Target.targetInfoChanged",
          "Target.attachedToTarget" ->
          ownContextTargetInfo(frame, ctx) ? EventDecision.forward() : EventDecision.drop();
      case "Target.detachedFromTarget" ->
          routedByAllowedSession(
              frame.params().path(FIELD_SESSION_ID).asString(null), ctx);
      default -> routedByAllowedSession(frame.sessionId(), ctx);
    };
  }

  /**
   * Recursively scans the params tree for {@code browserContextId}/{@code userContext} fields and
   * applies the three-way decision.
   *
   * @return {@code null} = sanitization passed and no rewrite is needed (proceed to layer 2);
   *     non-null = a final layer-1 decision (REJECT / PASS_WITH_REWRITE)
   */
  private CommandDecision sanitizeContextParams(CdpFrame frame, SlotRewriteContext ctx) {
    String own = ctx.contextId();
    ScanCounters counters = new ScanCounters();
    scan(frame.params(), own, counters);
    if (counters.foreign) {
      return CommandDecision.reject(REJECT_NOT_OWNED_CONTEXT);
    }

    if (frame.method() == null || !INJECT_METHODS.contains(frame.method())) {
      return null;
    }
    if (counters.occurrences == 0) {
      ObjectNode rewritten = paramsCopyOrEmpty(frame);
      rewritten.put(KEY_BROWSER_CONTEXT_ID, own);
      return CommandDecision.passWithRewrite(rewritten);
    }
    if (counters.nullSites == 0) {
      return null;
    }
    ObjectNode rewritten = paramsCopyOrEmpty(frame);
    injectNullContexts(rewritten, own);
    return CommandDecision.passWithRewrite(rewritten);
  }

  /**
   * A rewritable deep copy of params; when missing or not an object (a truncated protocol frame),
   * an empty object serves as the injection carrier.
   */
  private static ObjectNode paramsCopyOrEmpty(CdpFrame frame) {
    JsonNode params = frame.params();
    return params instanceof ObjectNode object ? object.deepCopy() : MAPPER.createObjectNode();
  }

  /**
   * Read-only recursive scan: counts context-field occurrences/NullNodes and flags foreign values.
   * Drills into containers (objects/arrays) at full depth — an enumerated list is unreliable, so a
   * generic rule plugs the gaps
   * (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2, layer-1
   * motivation).
   */
  private static void scan(JsonNode node, String own, ScanCounters counters) {
    if (node.isObject()) {
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        JsonNode value = entry.getValue();
        if (isContextKey(entry.getKey())) {
          counters.occurrences++;
          if (value.isTextual()) {
            if (!own.equals(value.asString())) {
              counters.foreign = true;
            }
          } else if (value.isNull()) {
            counters.nullSites++;
          } else {
            counters.foreign = true;
          }
        }
        if (value.isContainer()) {
          scan(value, own, counters);
        }
      }
    } else if (node.isArray()) {
      for (JsonNode item : node) {
        if (item.isContainer()) {
          scan(item, own, counters);
        }
      }
    }
  }

  /**
   * In-place injection on the deep copy: every NullNode context field is set to this slot's
   * contextId (sites are collected first, then written back in one pass, leaving the iteration view
   * untouched).
   */
  private static void injectNullContexts(ObjectNode params, String own) {
    List<InjectionSite> sites = new ArrayList<>();
    collectNullSites(params, sites);
    for (InjectionSite site : sites) {
      site.holder().put(site.key(), own);
    }
  }

  /**
   * Recursively collects the positions of context fields whose value is a NullNode (holder node +
   * field name).
   */
  private static void collectNullSites(JsonNode node, List<InjectionSite> sites) {
    if (node.isObject()) {
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        JsonNode value = entry.getValue();
        if (isContextKey(entry.getKey()) && value.isNull()) {
          sites.add(new InjectionSite((ObjectNode) node, entry.getKey()));
        }
        if (value.isContainer()) {
          collectNullSites(value, sites);
        }
      }
    } else if (node.isArray()) {
      for (JsonNode item : node) {
        if (item.isContainer()) {
          collectNullSites(item, sites);
        }
      }
    }
  }

  private static boolean isContextKey(String key) {
    return KEY_BROWSER_CONTEXT_ID.equals(key) || KEY_USER_CONTEXT.equals(key);
  }

  /**
   * Layer 2 decision (commands already admitted by layer 1; any method not listed passes through).
   */
  private CommandDecision commandDecision(CdpFrame frame, SlotRewriteContext ctx) {
    String method = frame.method();
    if (method == null) {
      return CommandDecision.passThrough();
    }
    return switch (method) {
      case "Target.setAutoAttach" ->
          frame.sessionId() == null

              ? CommandDecision.synthesize(MAPPER.createObjectNode())

              : CommandDecision.passThrough();
      case "Target.createBrowserContext" -> synthesizedContext(ctx);
      case "Target.getBrowserContexts" -> synthesizedContextList(ctx);

      case "Target.disposeBrowserContext", "Browser.close" ->
          CommandDecision.synthesize(MAPPER.createObjectNode());
      case "Target.attachToBrowserTarget" ->
          CommandDecision.reject("attaching to the browser target is not allowed");
      case "Target.sendMessageToTarget", "Target.dispatchMessageFromTarget" ->
          CommandDecision.reject("legacy non-flat message routing is not supported");
      case "Target.closeTarget", "Target.attachToTarget" -> targetGate(frame, ctx);

      case "Target.getTargetInfo" ->
          frame.params().path(FIELD_TARGET_ID).asString(null) == null
              ? CommandDecision.passThrough()
              : targetGate(frame, ctx);
      default -> CommandDecision.passThrough();
    };
  }

  /**
   * Synthesized {@code {"browserContextId": <own>}} result (createBrowserContext idempotent
   * disguise).
   */
  private static CommandDecision synthesizedContext(SlotRewriteContext ctx) {
    ObjectNode result = MAPPER.createObjectNode();
    result.put(KEY_BROWSER_CONTEXT_ID, ctx.contextId());
    return CommandDecision.synthesize(result);
  }

  /**
   * Synthesized {@code {"browserContexts": [<own>]}} result (getBrowserContexts sees only this
   * slot).
   */
  private static CommandDecision synthesizedContextList(SlotRewriteContext ctx) {
    ObjectNode result = MAPPER.createObjectNode();
    result.set(FIELD_BROWSER_CONTEXTS, MAPPER.createArrayNode().add(ctx.contextId()));
    return CommandDecision.synthesize(result);
  }

  /**
   * Allow-set check for target-domain commands (with targetId): targetId in allowed → PASS; not in
   * it or missing (fail-closed) → REJECT.
   */
  private CommandDecision targetGate(CdpFrame frame, SlotRewriteContext ctx) {
    String targetId = frame.params().path(FIELD_TARGET_ID).asString(null);
    return targetId != null && ctx.allowedTargetIds().contains(targetId)
        ? CommandDecision.passThrough()
        : CommandDecision.reject(REJECT_NOT_OWNED_TARGET);
  }

  /**
   * Whether the event's params.targetInfo.browserContextId matches this slot (missing counts as no
   * match — fail-closed).
   */
  private static boolean ownContextTargetInfo(CdpFrame frame, SlotRewriteContext ctx) {
    String contextId =
        frame.params().path(FIELD_TARGET_INFO).path(KEY_BROWSER_CONTEXT_ID).asString(null);
    return contextId != null && contextId.equals(ctx.contextId());
  }

  /**
   * sessionId routing: in the allowed set → FORWARD; {@code null}/not in it (fail-closed) → DROP.
   */
  private static EventDecision routedByAllowedSession(String sessionId, SlotRewriteContext ctx) {
    return sessionId != null && ctx.allowedSessionIds().contains(sessionId)
        ? EventDecision.forward()
        : EventDecision.drop();
  }

  /** Scan counters (total occurrences / NullNode count / foreign-value flag). */
  private static final class ScanCounters {
    private boolean foreign;
    private int occurrences;
    private int nullSites;
  }

  /** Injection site of a NullNode context field (holder node + field name). */
  private record InjectionSite(ObjectNode holder, String key) {}
}
