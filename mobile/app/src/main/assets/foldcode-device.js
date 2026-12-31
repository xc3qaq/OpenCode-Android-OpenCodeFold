import { Plugin } from "@opencode/plugin"
import { createConnection } from "node:net"

const tools = {
  SHELL: ["device_shell", "Run a command as the Android app UID. System services such as wm and dumpsys may deny access."],
  SHIZUKU: ["device_shizuku", "Run a shell command on the Android device using the authorized Shizuku service."],
  ROOT: ["device_root", "Run a shell command on the Android device as root using su."],
}

function execute(socketName, tool, command, signal, retry = true) {
  let sent = false
  return new Promise((resolve, reject) => {
    signal.throwIfAborted()
    const socket = createConnection({ path: "\0" + socketName })
    const abort = () => socket.destroy(new Error("Device command cancelled"))
    signal.addEventListener("abort", abort, { once: true })
    socket.on("close", () => {
      signal.removeEventListener("abort", abort)
      reject(new Error("设备桥连接已关闭"))
    })
    socket.setTimeout(80000, () => socket.destroy(new Error("Device shell timed out")))
    socket.on("error", reject)
    socket.on("connect", () => {
      const body = Buffer.from(tool + "\n" + command)
      const size = Buffer.alloc(4)
      size.writeUInt32BE(body.length)
      sent = true
      socket.write(Buffer.concat([size, body]))
    })
    let result = ""
    socket.setEncoding("utf8")
    socket.on("data", chunk => { result += chunk })
    socket.on("end", () => {
      if (result.startsWith("OK\n")) resolve({ content: result.slice(3) })
      else if (result) resolve({ content: "设备命令失败：" + result })
      else reject(new Error("未收到设备桥响应"))
    })
  }).catch(error => {
    signal.throwIfAborted()
    if (retry && !sent && error.code === "ECONNRESET") return execute(socketName, tool, command, signal, false)
    const detail = sent ? "命令执行结果未知，请先核实执行状态" : "命令未发送"
    return { content: `设备桥连接异常，${detail}（${error.message}）` }
  })
}

export default Plugin.define({
  id: "foldcode-device",
  async setup(ctx) {
    const socketName = process.env.FOLDCODE_SOCKET
    if (!socketName) return
    await ctx.tool.transform(editor => {
      for (const [tool, [name, description]] of Object.entries(tools)) {
        editor.add({
          name,
          description: description + " Runs outside Ubuntu. Returns combined output and exit status.",
          input: {
            type: "object",
            properties: { command: { type: "string", minLength: 1, maxLength: 32768 } },
            required: ["command"],
            additionalProperties: false,
          },
          execute: ({ command }, context) => execute(socketName, tool, command, context.signal),
        })
      }
    })
  },
})
