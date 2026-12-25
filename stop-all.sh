#!/bin/sh
# AnnoSoft 全栈停止：OneBot 协议端（LLBot）、GPT-SoVITS、后端(8080)、前端 dev server(5173)
# 用法: ./stop-all.sh   幂等——没在运行的直接跳过；后端/前端按监听端口定位，误杀面最小

# 1) OneBot 协议端：LLBot（纯协议 direct 模式）
# 匹配 bin/ 下的启动器（cdb7d47d1）与 node 子进程（路径含 LuckyLillia/bin/），
# 不用裸 LuckyLillia——避免误杀命令行里带该目录名的其他命令（如 tail/vim 日志）
if pgrep -f "LuckyLillia/bin/" >/dev/null 2>&1; then
  pkill -f "LuckyLillia/bin/" 2>/dev/null
  i=0
  while pgrep -f "LuckyLillia/bin/" >/dev/null 2>&1 && [ "$i" -lt 5 ]; do
    sleep 1
    i=$((i + 1))
  done
  if pgrep -f "LuckyLillia/bin/" >/dev/null 2>&1; then
    pkill -9 -f "LuckyLillia/bin/" 2>/dev/null
    echo "[停止] LLBot（优雅退出超时，已强杀）"
  else
    echo "[停止] LLBot"
  fi
else
  echo "[跳过] LLBot 未运行"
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