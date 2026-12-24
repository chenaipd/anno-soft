#!/bin/sh
# AnnoSoft 全栈停止：OneBot 协议端（LLBot；回退模板时 QQ/NapCat）、GPT-SoVITS、后端(8080)、前端 dev server(5173)
# 用法: ./stop-all.sh   幂等——没在运行的直接跳过；后端/前端按监听端口定位，误杀面最小
# 注意: 回退 NapCat 时 QQ 是整个应用退出（单进程模式下 NapCat 跑在 QQ 主进程里），个人 QQ 也会一并退

# 1) OneBot 协议端：LLBot（默认，纯协议 direct 模式）
if pgrep -f "LuckyLillia" >/dev/null 2>&1; then
  pkill -f "LuckyLillia" 2>/dev/null
  echo "[停止] LLBot"
else
  echo "[跳过] LLBot 未运行"
fi

# 1b) 应急回退模板：QQ/NapCat（先优雅退出，10s 未退再强杀）
if pgrep -f "MacOS/QQ" >/dev/null 2>&1; then
  osascript -e 'quit app "QQ"' 2>/dev/null
  i=0
  while pgrep -f "MacOS/QQ" >/dev/null 2>&1 && [ "$i" -lt 10 ]; do
    sleep 1
    i=$((i + 1))
  done
  if pgrep -f "MacOS/QQ" >/dev/null 2>&1; then
    pkill -f "MacOS/QQ" 2>/dev/null
    echo "[停止] QQ/NapCat（优雅退出超时，已强杀）"
  else
    echo "[停止] QQ/NapCat"
  fi
else
  echo "[跳过] QQ/NapCat 未运行"
fi

# 2) GPT-SoVITS（api_v2 服务）
if pgrep -f "api_v2.py" >/dev/null 2>&1; then
  pkill -f "api_v2.py" 2>/dev/null
  echo "[停止] GPT-SoVITS"
else
  echo "[跳过] GPT-SoVITS 未运行"
fi

# 3) 后端 / 4) 前端：按监听端口找进程
stop_port() {
  pids=$(lsof -nP -tiTCP:"$2" -sTCP:LISTEN 2>/dev/null)
  if [ -n "$pids" ]; then
    echo "$pids" | xargs kill 2>/dev/null
    echo "[停止] $1（端口 $2，PID: $(echo $pids | tr '\n' ' ')）"
  else
    echo "[跳过] $1 未运行（端口 $2）"
  fi
}
stop_port "后端" 8080
stop_port "前端 dev server" 5173