let chatId = "";
let chatAbort;

function chatMessage(role, content) {
  const row = document.createElement("div");
  row.className = "chat-message";
  const label = document.createElement("strong");
  label.textContent = role === "USER" ? "你" : "AI";
  const text = document.createElement("span");
  text.textContent = content || "";
  row.append(label, text);
  $("chatLog").append(row);
  $("chatLog").scrollTop = $("chatLog").scrollHeight;
  return text;
}

function chatBusy(busy) {
  for (const id of ["sendChat", "newChat", "chatConversation", "chatInput", "refreshChatHistory"]) $(id).disabled = busy;
  $("stopChat").disabled = !busy;
  $("deleteChat").disabled = busy || !chatId;
}

function newChat() {
  chatId = "";
  $("chatConversation").value = "";
  $("chatLog").replaceChildren();
  $("chatInput").value = "";
  $("chatStatus").textContent = "输入问题开始对话";
  $("deleteChat").disabled = true;
}

async function chatList() {
  $("chatHistoryStatus").textContent = "正在加载历史会话…";
  $("refreshChatHistory").disabled = true;
  try {
    const conversations = await request("/chat/list");
    const select = $("chatConversation");
    select.replaceChildren(new Option("＋ 新对话", ""));
    for (const conversation of conversations) {
      const date = conversation.updatedAt ? new Date(conversation.updatedAt) : null;
      const time = date && !Number.isNaN(date.getTime()) ? " · " + date.toLocaleString("zh-CN") : "";
      select.add(new Option((conversation.title || "未命名对话") + time, conversation.conversationId));
    }
    select.value = chatId;
    $("chatHistoryStatus").textContent = conversations.length
      ? `共 ${conversations.length} 个会话，点击查看并继续对话`
      : "暂无历史会话，发送问题后自动保存";
  } catch (error) {
    $("chatHistoryStatus").textContent = "历史加载失败：" + error.message;
    throw error;
  } finally {
    $("refreshChatHistory").disabled = Boolean(chatAbort);
  }
}

$("refreshChatHistory").onclick = async () => {
  try { await chatList(); } catch (error) { $("chatStatus").textContent = error.message; }
};
$("deleteChat").onclick = async () => {
  if (!chatId || chatAbort || !confirm("确定删除该会话及其全部消息？删除后无法恢复。")) return;
  const id = chatId;
  chatBusy(true);
  $("stopChat").disabled = true;
  $("chatStatus").textContent = "正在删除会话…";
  try {
    const deleted = await request("/chat/" + encodeURIComponent(id), { method: "DELETE" });
    if (deleted !== true) throw new Error("删除失败，请刷新历史后重试");
    newChat();
    $("chatStatus").textContent = "会话已删除";
    await chatList();
  } catch (error) {
    $("chatStatus").textContent = error.message;
  } finally {
    chatBusy(false);
  }
};
$("openChat").onclick = async () => {
  $("chatDialog").showModal();
  try {
    await chatList();
  } catch (error) {
    $("chatStatus").textContent = error.message;
  }
};
$("closeChat").onclick = () => $("chatDialog").close();
$("chatDialog").addEventListener("close", () => chatAbort?.abort());
$("chatDialog").addEventListener("cancel", () => chatAbort?.abort());
$("stopChat").onclick = () => chatAbort?.abort();
$("newChat").onclick = newChat;
document.addEventListener("signed-out", () => {
  chatAbort?.abort();
  $("chatDialog").close();
  newChat();
  $("chatConversation").replaceChildren(new Option("新对话", ""));
});

$("chatConversation").onchange = async () => {
  chatId = $("chatConversation").value;
  $("chatLog").replaceChildren();
  if (!chatId) return newChat();
  chatBusy(true);
  $("chatStatus").textContent = "正在加载历史消息…";
  $("stopChat").disabled = true;
  try {
    const messages = await request("/chat/messages?" + new URLSearchParams({ conversationId: chatId }));
    for (const message of messages) {
      if (["USER", "ASSISTANT"].includes(message.type)) chatMessage(message.type, message.content);
    }
    $("chatStatus").textContent = "可以继续提问";
  } catch (error) {
    $("chatStatus").textContent = error.message;
    chatId = "";
    $("chatConversation").value = "";
    $("chatLog").replaceChildren();
  } finally {
    chatBusy(false);
  }
};

// SSE 帧可能跨网络分片；token 为 JSON 字符串，保留空格、换行及中文。
async function readChatStream(response, onEvent) {
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = "";
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += value;
      let boundary;
      while ((boundary = /\r?\n\r?\n/.exec(buffer))) {
        const frame = buffer.slice(0, boundary.index);
        buffer = buffer.slice(boundary.index + boundary[0].length);
        let event = "message";
        const data = [];
        for (const line of frame.split(/\r?\n/)) {
          if (line.startsWith("event:")) event = line.slice(6).trim();
          if (line.startsWith("data:")) data.push(line.slice(5).replace(/^ /, ""));
        }
        if (data.length) onEvent(event, data.join("\n"));
      }
    }
  } finally {
    await reader.cancel().catch(() => {});
    reader.releaseLock();
  }
}

$("chatForm").addEventListener("submit", async event => {
  event.preventDefault();
  const content = $("chatInput").value.trim();
  if (!content || chatAbort) return;
  const controller = new AbortController();
  chatAbort = controller;
  chatBusy(true);
  chatMessage("USER", content);
  const answer = chatMessage("ASSISTANT", "");
  $("chatInput").value = "";
  $("chatStatus").textContent = "正在生成回答…";
  let completed = false;
  try {
    const body = new URLSearchParams({ content });
    if (chatId) body.set("conversationId", chatId);
    const response = await fetch("/chat/send", {
      method: "POST", body, credentials: "same-origin", signal: controller.signal,
      headers: { Accept: "text/event-stream" }
    });
    if (response.status === 401) {
      setAuthenticated(null);
      $("loginMessage").textContent = "请先登录或重新登录";
      throw new Error("请先登录或重新登录");
    }
    if (!response.ok) throw new Error("发送失败：HTTP " + response.status);
    if (!response.headers.get("Content-Type")?.includes("text/event-stream") || !response.body) {
      throw new Error("对话接口未返回 SSE 流");
    }
    await readChatStream(response, (type, data) => {
      if (type === "conversation") chatId = data;
      if (type === "token") {
        answer.textContent += JSON.parse(data);
        $("chatLog").scrollTop = $("chatLog").scrollHeight;
      }
      if (type === "error") throw new Error(data);
      if (type === "done") completed = true;
    });
    if (!completed) throw new Error("连接已中断，回答可能不完整");
    $("chatStatus").textContent = "回答完成";
  } catch (error) {
    $("chatStatus").textContent = error.name === "AbortError" ? "已停止生成，回答可能不完整" : error.message;
  } finally {
    chatAbort = undefined;
    chatBusy(false);
    if (chatId && $("chatDialog").open) {
      try { await chatList(); } catch (error) { $("chatStatus").textContent = error.message; }
    }
  }
});
