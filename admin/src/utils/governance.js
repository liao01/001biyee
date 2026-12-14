export function createGovernanceClient(http, root) {
  let selection = 0
  let retry
  const url = id => root + '/' + encodeURIComponent(id)
  return {
    clear() { selection++; retry = null },
    async read(id) {
      const request = ++selection
      try {
        const {data} = await http.get(url(id))
        if (request !== selection) return null
        if (!data?.success || !data.content) throw new Error('读取证据失败')
        return data.content
      } catch (error) {
        if (request !== selection) return null
        throw error
      }
    },
    async resolve(id, outcome, reason) {
      if (!retry || retry.id !== id || retry.body.outcome !== outcome || retry.body.reason !== reason) {
        retry = {id, body: {commandId: crypto.randomUUID(), outcome, reason}}
      }
      const result = await http.post(url(id) + '/resolution', retry.body)
      if (result.status !== 204) throw new Error('提交失败')
      retry = null
    },
  }
}
