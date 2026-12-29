package com.myhobbyislearning.fibersocial.chat

/**
 * Golden fixture: redacted captures of the test group's chatroom (2026-12-26, capture step chat-1 of
 * epic #754). Only the test account's own "FiberSocial QA - please ignore" line is kept. The account name
 * and the chat client id are `[REDACTED]` by the capture tool. See `docs/planning/group-chat.md`.
 * The HTML snippets are cuts from the page, so a snippet may start or end inside an element.
 */

/** The group page's chat box (`div#chat`): the link carries the chat id; the text is the room's state. */
internal val GROUP_PAGE_CHAT_BOX_HTML = """
<div class="box" id="chat" style="margin-top: 10px;">
<div class="box_title">
chat room
</div>
<div class="box_contents" style="padding-left: 12px;">
<div class="status" style="height: 36px; width: 220px;line-height: 36px;text-align: center;">
<img alt="" aria-hidden="true" class="inline icon_16 o-icon--chat o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/comment.svg?v=34">
<a href="https://www.ravelry.com/chats/25058" class="color-text_base" style="text-decoration: underline;">chat room is empty</a>
</div>
<div class="last_message color-text_understated" style="text-align: center; font-size: .9em; padding-top: 5px;">
last message:
about 5 hours
ago
</div>
</div>
</div>
""".trimIndent()

/**
 * The chat page's log (`#talk_messages`) with its title: history is rendered into the page. Holds a
 * join notice (`status_message`) and one message (`div.message`: name, `div.time` as a local clock time,
 * `message_body markdown`). Ids are `chat_message_<chatMessageId>`.
 */
internal val CHAT_PAGE_HISTORY_HTML = """
<div class="chat__title" id="chat_title">
FiberSocial App Test Group - super long name on purpose Chat
</div>
<div class="window" id="talk_messages" style="border-width: medium 1px 1px; border-style: none solid solid; border-color: currentcolor rgb(204, 204, 204) rgb(204, 204, 204); border-image: none; overflow: auto; height: 505px;">
<div class="chat_message" id="chat_message_17076843">
<div class="status_message entry_message" style="padding: 10px;">
<strong>[REDACTED]</strong>
has joined the chat
</div>
</div>
<div style="clear:both;" class="c_d"></div>

<div class="chat_message" id="chat_message_17076844">
<div class="message">
<span class="message_title">
<div class="name">
[REDACTED]
</div>
</span>
<div class="time">
 4:55 PM
</div>
<div class="message_body markdown">

<p>FiberSocial QA - please ignore</p>

</div>
</div>
<div style="clear:both;" class="c_d"></div>
</div>
<div style="clear:both;" class="c_d"></div>
</div>
""".trimIndent()

/** The chat page's input area: the textarea and the send button, which calls `R.chat.talk(chatId, text)`. */
internal val CHAT_PAGE_INPUT_HTML = """
<div id="interactive" style="position: relative;">
<textarea class="chat__input" id="chat_message" style=""></textarea>
<br clear="all">
<div id="buttons" style="text-align: right; background-color: transparent;">
<a href="#" class="clicker clicker_container clicker_v2 clicker_v2--standard" onclick="R.chat.talk(25058, ${'$'}('chat_message').value); return false;; return false;" role="button"><span>Send message</span></a>
<span class="loading_indicator loading_animation" id="default_indicator" style="display: none;"></span>
</div>
</div>
""".trimIndent()

/** The "who is here" sidebar (`#chat_users`) and the `R.chat.initialize(chatId, client)` call. */
internal val CHAT_PAGE_SIDEBAR_HTML = """
<div id="chat_users" style="margin-bottom: 2em; margin-top: 1em;"><ul>
<li>

<a href="https://www.ravelry.com/people/[REDACTED]">[REDACTED]</a>
</li>
</ul>
</div>
<br clear="all">
<script type="text/javascript">
//<![CDATA[
addDOMLoadEvent(function() { R.chat.initialize(25058, '[REDACTED]'); });
//]]>
</script>
""".trimIndent()

/**
 * The group page's chat box of the test group with [state] as the room link text and [lastMessage]
 * as the "last message" line, or no such line when it is null (capture checks A1 to A3, 2026-12-29).
 */
internal fun groupPageChatBox(state: String, lastMessage: String?): String = """
<div class="box" id="chat" style="margin-top: 10px;">
<div class="box_title">chat room</div>
<div class="box_contents" style="padding-left: 12px;">
<div class="status"><a href="https://www.ravelry.com/chats/25058">$state</a></div>
${if (lastMessage == null) "" else "<div class=\"last_message\">\nlast message:\n$lastMessage\nago\n</div>"}
</div>
</div>
""".trimIndent()
