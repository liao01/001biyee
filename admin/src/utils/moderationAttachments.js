// Owns object URLs so stale requests cannot retain candidate attachments.
export function createAttachmentLoader(http, root, urls = URL, collection = 'cases') {
  let generation = 0
  let owned = []
  function clear() {
    generation++
    owned.forEach(url => urls.revokeObjectURL(url))
    owned = []
  }
  async function load(id, count) {
    clear()
    const current = generation
    const results = await Promise.all(Array.from({ length: count }, async (_, index) => {
      try {
        const response = await http.get(`${root}/${collection}/${encodeURIComponent(id)}/attachments/${index}`, { responseType: 'blob' })
        if (current !== generation) return null
        if (!response.data?.type?.startsWith('image/')) throw new Error('invalid image')
        const url = urls.createObjectURL(response.data)
        owned.push(url)
        return { index, url }
      } catch { return { index, error: true } }
    }))
    return current === generation ? results.filter(Boolean) : null
  }
  function loadCase(item) {
    return load(item.id, item.attachmentsAvailable ? item.attachmentCount || 0 : 0)
  }
  return { load, loadCase, clear }
}
