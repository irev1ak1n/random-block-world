// Headless protocol client driven by JSON lines on stdin. It knows nothing about
// the mod: it speaks the vanilla protocol, like an unmodded game client.
'use strict'
const mineflayer = require('mineflayer')
const readline = require('readline')
const { Vec3 } = require('vec3')

const [, , username, version, port] = process.argv
const bot = mineflayer.createBot({ host: '127.0.0.1', port: Number(port), username, version, auth: 'offline' })

const send = (message) => process.stdout.write(JSON.stringify(message) + '\n')
let commandNames = []
let chunksReceived = 0
bot._client.on('declare_commands', (packet) => {
  const root = packet.nodes[packet.rootIndex]
  commandNames = root.children.map((i) => packet.nodes[i].extraNodeData && packet.nodes[i].extraNodeData.name)
})
bot._client.on('map_chunk', () => { chunksReceived++ })
bot.once('spawn', () => send({ event: 'spawn' }))
bot.on('messagestr', (text) => send({ event: 'message', text }))
bot.on('kicked', (reason) => send({ event: 'kicked', reason: JSON.stringify(reason) }))
bot.on('error', (error) => send({ event: 'error', error: String(error) }))
bot.on('end', (reason) => { send({ event: 'end', reason }); process.exit(0) })

const vec = (p) => new Vec3(p[0], p[1], p[2])
const operations = {
  state: () => ({
    position: bot.entity.position.toArray(),
    dimension: bot.game.dimension,
    health: bot.health,
    gameMode: bot.game.gameMode,
    commands: commandNames,
    chunksReceived,
    items: bot.inventory.items().map((i) => i.name)
  }),
  block: (m) => {
    const block = bot.blockAt(vec(m.pos))
    return block ? { name: block.name, properties: block.getProperties() } : null
  },
  blocks: (m) => m.positions.map((p) => { const b = bot.blockAt(vec(p)); return b ? b.name : null }),
  dig: async (m) => {
    const block = bot.blockAt(vec(m.pos))
    await bot.dig(block, true)
    return true
  },
  equip: async (m) => {
    const item = bot.inventory.items().find((i) => i.name === m.item)
    if (!item) throw new Error('no ' + m.item)
    await bot.equip(item, 'hand')
    return true
  },
  place: async (m) => {
    await bot.placeBlock(bot.blockAt(vec(m.pos)), vec(m.face || [0, 1, 0]))
    return true
  },
  activate: async (m) => {
    await bot.activateBlock(bot.blockAt(vec(m.pos)))
    return true
  },
  walk: async (m) => {
    bot.setControlState('forward', true)
    await new Promise((resolve) => setTimeout(resolve, m.millis))
    bot.setControlState('forward', false)
    return bot.entity.position.toArray()
  },
  chat: (m) => { bot.chat(m.text); return true },
  quit: () => { setTimeout(() => bot.quit(), 50); return true }
}

readline.createInterface({ input: process.stdin }).on('line', async (line) => {
  const message = JSON.parse(line)
  try {
    send({ id: message.id, result: await operations[message.op](message) })
  } catch (error) {
    send({ id: message.id, error: String(error && error.message || error) })
  }
})
