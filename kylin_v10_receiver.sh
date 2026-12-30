#!/usr/bin/env bash
# 麒麟 V10 端 Base64 常驻接收脚本
# 用法: chmod +x kylin_v10_receiver.sh && ./kylin_v10_receiver.sh

set -u

OUT_FILE="$HOME/gemini_received.txt"

detect_clipboard_cmd() {
    if command -v xclip >/dev/null 2>&1; then
        echo "xclip -selection clipboard"
    elif command -v xsel >/dev/null 2>&1; then
        echo "xsel --clipboard --input"
    elif command -v wl-copy >/dev/null 2>&1; then
        echo "wl-copy"
    else
        echo ""
    fi
}

CLIP_CMD="$(detect_clipboard_cmd)"

echo "=================================================="
echo "  CH9329F -> 麒麟 V10 无损接收端已启动"
echo "  ⚠️  请确保本终端当前处于【英文输入法】状态！"
if [ -n "$CLIP_CMD" ]; then
    echo "  📋 剪贴板后端: $CLIP_CMD"
else
    echo "  📄 未检测到 xclip/xsel，将自动保存到: $OUT_FILE"
    echo "     (如需直接进剪贴板，可运行: sudo apt install xclip)"
fi
echo "  按 Ctrl+C 退出脚本"
echo "=================================================="

COUNT=0
while true; do
    COUNT=$((COUNT + 1))
    echo ""
    echo "[$COUNT] >>> 等待手机端发送数据 (发送完毕后手机会自动发 Ctrl+D)..."

    TMP_FILE="$(mktemp)"
    if base64 -d -i > "$TMP_FILE" 2>/dev/null; then
        SIZE=$(wc -c < "$TMP_FILE")
        if [ "$SIZE" -gt 0 ]; then
            cp "$TMP_FILE" "$OUT_FILE"
            if [ -n "$CLIP_CMD" ]; then
                eval "$CLIP_CMD" < "$TMP_FILE"
                echo "✅ 接收成功 (${SIZE} 字节)！已写入剪贴板（直接 Ctrl+V 粘贴），同时备份到 $OUT_FILE"
            else
                echo "✅ 接收成功 (${SIZE} 字节)！已保存到 $OUT_FILE"
            fi
        else
            echo "ℹ️ 收到空数据，继续等待..."
        fi
    else
        echo "❌ Base64 解码失败：请检查是否处于英文输入法、或适当调大手机端按键间隔(ms)"
    fi
    rm -f "$TMP_FILE"
done
