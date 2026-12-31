import { strict as assert } from "node:assert"
import { readFile } from "node:fs/promises"
import { createServer, Socket } from "node:net"
import { test } from "node:test"

const source = await readFile(new URL("../../../../mobile/app/src/main/assets/foldcode-device.js", import.meta.url), "utf8")
const plugin = await import("data:text/javascript;base64," + Buffer.from(
  source.replace('import { Plugin } from "@opencode/plugin"', 'const Plugin = { define: p => p }')
).toString("base64"))

async function setup(t, handle) {
  const name = "foldcode-test-" + crypto.randomUUID()
  const server = createServer(socket => {
    socket.on("error", () => {})
    socket.once("data", data => handle(socket, data.subarray(4).toString()))
  })
  await new Promise(r => server.listen("\0" + name, r))
  t.after(() => server.close())
  const tools = {}
  const previous = process.env.FOLDCODE_SOCKET
  process.env.FOLDCODE_SOCKET = name
  await plugin.default.setup({ tool: { transform: fn => fn({ add: tool => { tools[tool.name] = tool } }) } })
  if (previous === undefined) delete process.env.FOLDCODE_SOCKET
  else process.env.FOLDCODE_SOCKET = previous
  return (command, signal = new AbortController().signal) => tools.device_shell.execute({ command }, { signal })
}

const skip = process.platform === "win32"

test("a disconnected or denied call leaves sibling tool results intact without replay", { skip }, async t => {
  const received = []
  const run = await setup(t, (socket, request) => {
    received.push(request)
    if (request === "SHELL\nlost") return socket.destroy()
    if (request === "SHELL\ndenied") return socket.end("设备 Shell 已关闭")
    setTimeout(() => socket.end("OK\nexit: 0\n" + request), 50)
  })
  const [first, lost, denied, last] = await Promise.all(["one", "lost", "denied", "two"].map(c => run(c)))
  assert.equal(first.content, "exit: 0\nSHELL\none")
  assert.match(lost.content, /连接|断开|结果未知/)
  assert.match(denied.content, /设备 Shell 已关闭/)
  assert.equal(last.content, "exit: 0\nSHELL\ntwo")
  assert.equal(received.length, 4)
})

test("a reset before sending can reconnect once", { skip }, async t => {
  const run = await setup(t, socket => socket.end("OK\nexit: 0"))
  function reset() {
    queueMicrotask(() => this.destroy(Object.assign(new Error("reset"), { code: "ECONNRESET" })))
    return this
  }
  const connect = t.mock.method(Socket.prototype, "connect")
  connect.mock.mockImplementationOnce(reset)
  assert.equal((await run("first")).content, "exit: 0")
  assert.equal(connect.mock.callCount(), 2)
  connect.mock.mockImplementation(reset)
  assert.match((await run("second")).content, /未发送/)
  assert.equal(connect.mock.callCount(), 4)
})

test("cancelling a running call closes its own socket and rejects", { skip }, async t => {
  const abort = new AbortController()
  const closed = Promise.withResolvers()
  const run = await setup(t, socket => {
    socket.on("close", closed.resolve)
    abort.abort()
  })
  await assert.rejects(run("wait", abort.signal))
  await closed.promise
  await assert.rejects(run("never", abort.signal))
})
