export const imageTypes = ['image/png', 'image/jpeg', 'image/gif', 'image/webp']

export async function readImage(file) {
  if (!file || !imageTypes.includes(file.type) || !file.size || file.size > 2 * 1024 * 1024) {
    throw new Error('请选择不超过 2 MiB 的 PNG、JPEG、GIF 或 WebP 图片')
  }
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(reader.result)
    reader.onerror = () => reject(new Error('图片读取失败'))
    reader.readAsDataURL(file)
  })
}
