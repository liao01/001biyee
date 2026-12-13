export function createOperations(http, root) {
  let pending
  return {
    async read() {
      const { data } = await http.get(root)
      const board = data?.content
      if (!data?.success || !Array.isArray(board?.calls) || !Array.isArray(board?.risks)
          || !Array.isArray(board?.tasks) || !board?.actions) throw new Error('Invalid operations response')
      return board
    },
    async decide(task, action) {
      if (!task.actions.includes(action)) throw new Error('Unavailable task action')
      const key = JSON.stringify([task.id, task.version, action])
      if (pending?.key !== key) {
        pending = { key, command: { commandId: crypto.randomUUID(), expectedVersion: task.version, action } }
      }
      const result = await http.post(`${root}/tasks/${encodeURIComponent(task.id)}/decisions`, pending.command)
      if (result.status !== 204) throw new Error('Invalid task decision response')
      if (pending?.key === key) pending = undefined
    },
  }
}
