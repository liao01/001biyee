// Sequence requests so an earlier filter cannot overwrite the selected filter.
export function createModerationQueue(http, root) {
  let sequence = 0
  return {
    invalidate() { sequence++ },
    async load(state, cursor) {
      const current = ++sequence
      const params = { limit: 50 }
      if (state) params.state = state
      if (cursor) params.cursor = cursor
      try {
        const response = await http.get(`${root}/cases`, { params })
        if (current !== sequence) return null
        if (!response.data?.success || !Array.isArray(response.data.content?.items)) throw new Error('Invalid queue response')
        return response.data.content
      } catch (error) {
        if (current !== sequence) return null
        throw error
      }
    }
  }
}
