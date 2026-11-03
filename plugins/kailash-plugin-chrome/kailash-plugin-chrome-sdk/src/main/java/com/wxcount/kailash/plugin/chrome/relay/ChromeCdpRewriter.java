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

public final class ChromeCdpRewriter implements CdpRelayHooks {

  static final String REJECT_NOT_OWNED_CONTEXT = "browserContextId not owned by slot";

  static final String REJECT_NOT_OWNED_TARGET = "targetId not owned by slot";

  private static final String KEY_BROWSER_CONTEXT_ID = "browserContextId";
  private static final String KEY_USER_CONTEXT = "userContext";
  private static final String FIELD_BROWSER_CONTEXTS = "browserContexts";
  private static final String FIELD_TARGET_INFO = "targetInfo";
  private static final String FIELD_TARGET_ID = "targetId";
  private static final String FIELD_SESSION_ID = "sessionId";

  private static final ObjectMapper MAPPER = new ObjectMapper();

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

  private static ObjectNode paramsCopyOrEmpty(CdpFrame frame) {
    JsonNode params = frame.params();
    return params instanceof ObjectNode object ? object.deepCopy() : MAPPER.createObjectNode();
  }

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

  private static void injectNullContexts(ObjectNode params, String own) {
    List<InjectionSite> sites = new ArrayList<>();
    collectNullSites(params, sites);
    for (InjectionSite site : sites) {
      site.holder().put(site.key(), own);
    }
  }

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

  private static CommandDecision synthesizedContext(SlotRewriteContext ctx) {
    ObjectNode result = MAPPER.createObjectNode();
    result.put(KEY_BROWSER_CONTEXT_ID, ctx.contextId());
    return CommandDecision.synthesize(result);
  }

  private static CommandDecision synthesizedContextList(SlotRewriteContext ctx) {
    ObjectNode result = MAPPER.createObjectNode();
    result.set(FIELD_BROWSER_CONTEXTS, MAPPER.createArrayNode().add(ctx.contextId()));
    return CommandDecision.synthesize(result);
  }

  private CommandDecision targetGate(CdpFrame frame, SlotRewriteContext ctx) {
    String targetId = frame.params().path(FIELD_TARGET_ID).asString(null);
    return targetId != null && ctx.allowedTargetIds().contains(targetId)
        ? CommandDecision.passThrough()
        : CommandDecision.reject(REJECT_NOT_OWNED_TARGET);
  }

  private static boolean ownContextTargetInfo(CdpFrame frame, SlotRewriteContext ctx) {
    String contextId =
        frame.params().path(FIELD_TARGET_INFO).path(KEY_BROWSER_CONTEXT_ID).asString(null);
    return contextId != null && contextId.equals(ctx.contextId());
  }

  private static EventDecision routedByAllowedSession(String sessionId, SlotRewriteContext ctx) {
    return sessionId != null && ctx.allowedSessionIds().contains(sessionId)
        ? EventDecision.forward()
        : EventDecision.drop();
  }

  private static final class ScanCounters {
    private boolean foreign;
    private int occurrences;
    private int nullSites;
  }

  private record InjectionSite(ObjectNode holder, String key) {}
}
