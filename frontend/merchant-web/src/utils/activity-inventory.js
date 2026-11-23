export function inventoryDisplay(activity) {
  const published = Boolean(activity.publishedAt)
    || ['PUBLISHED', 'FINISHED'].includes(activity.status)
  if (!published) {
    return { label: '配置库存', text: `${activity.totalStock} 件`, unavailable: false }
  }
  const stock = activity.availableStock
  const unavailable = !Number.isInteger(stock) || stock < 0 || stock > activity.totalStock
  return {
    label: activity.status === 'FINISHED' ? '当前剩余库存' : '剩余库存',
    text: unavailable ? '库存暂不可用' : `${stock} / ${activity.totalStock}`,
    unavailable,
  }
}
