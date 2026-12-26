package com.myhobbyislearning.fibersocial.chat

/**
 * Golden fixture: redacted captures of the chat's live traffic (2026-12-26, capture step chat-1 of epic
 * #754): one frame of `wss://websocket2.ravelry.com/nchan/sub?id=chat<chatId>` (subprotocol
 * `ws+meta.nchan`) and the `GET /chats/<chatId>/users?compare=<ids>` response. See
 * `docs/planning/group-chat.md`.
 */

/** One raw received frame: `id: <epoch seconds>:<tag>`, a content-type line, a blank line, then JSON. */
internal val CHAT_NCHAN_FRAME = "id: " + "1798322158:0" + "\ncontent-type: application/x-www-form-urlencoded\n\n" +
    "{\"timestamp\":\"0-Sat Dec 26 2026 21:55:57 GMT+0000 (Coordinated Universal Time)\",\"chatMessageId\":17076844,\"message\":\"<div class=\\\"chat_message\\\" id=\\\"chat_message_17076844\\\">\\n<div class=\\\"message\\\">\\n<span class=\\\"message_title\\\">\\n<div class=\\\"name\\\">\\n[REDACTED]\\n</div>\\n</span>\\n<div class=\\\"time\\\">\\n 4:55 PM\\n</div>\\n<div class=\\\"message_body markdown\\\">\\n\\n<p>FiberSocial QA - please ignore</p>\\n\\n</div>\\n</div>\\n<div style=\\\"clear:both;\\\" class=\\\"c_d\\\"></div>\\n</div>\\n<div style=\\\"clear:both;\\\" class=\\\"c_d\\\"></div>\\n\",\"options\":\"{\\\"user_id\\\":14632454,\\\"message\\\":\\\"\\\\n<p>FiberSocial QA - please ignore</p>\\\\n\\\",\\\"messageType\\\":0}\"}"

/** The `/users` response: a script (not JSON) that calls `R.chat.setActiveUsers` and updates `#chat_users`. */
internal val CHAT_USERS_RESPONSE = "R.chat.setActiveUsers([1117569]);\nElement.update(\"chat_users\", \"\\u003Cul\\u003E\\n\\u003Cli\\u003E\\n\\n\\u003Ca href=\\\"https://www.ravelry.com/people/[REDACTED]\\\"\\u003E[REDACTED]\\u003C/a\\u003E\\n\\u003C/li\\u003E\\n\\u003C/ul\\u003E\\n\");"
