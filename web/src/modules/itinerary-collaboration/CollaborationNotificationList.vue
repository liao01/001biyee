<template>
  <section class="collaboration-notifications" aria-labelledby="collaboration-notification-title">
    <div class="collaboration-section-heading">
      <div>
        <p class="travel-page__eyebrow">COLLABORATION</p>
        <h3 id="collaboration-notification-title">协作通知</h3>
      </div>
    </div>
    <p v-if="loading" class="collaboration-muted" role="status">正在获取协作通知…</p>
    <div v-else-if="error" class="collaboration-inline-error" role="status">{{ error }}</div>
    <p v-else-if="!notifications.length" class="collaboration-muted">暂无协作通知。</p>
    <ol v-else class="collaboration-notification-list">
      <li v-for="notification in notifications" :key="notification.id" :class="{ 'is-unread': !notification.readAt }">
        <div>
          <strong>{{ label(notification.notificationType) }}</strong>
          <time :datetime="notification.createdAt">{{ formatTime(notification.createdAt) }}</time>
        </div>
        <button
          v-if="!notification.readAt"
          class="itinerary-text-button"
          type="button"
          aria-label="标记协作通知为已读"
          @click="$emit('mark-read', notification.id)"
        >标为已读</button>
      </li>
    </ol>
    <button v-if="hasMore" class="travel-secondary-button" type="button" aria-label="加载更多协作通知" :disabled="loading" @click="$emit('load-more')">加载更多</button>
  </section>
</template>

<script setup>
defineProps({
  notifications: { type: Array, required: true },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  hasMore: { type: Boolean, default: false },
})
defineEmits(['mark-read', 'load-more'])

const labels = {
  INVITATION_RECEIVED: '收到一项行程协作邀请',
  INVITATION_ACCEPTED: '协作邀请已接受',
  INVITATION_DECLINED: '协作邀请已拒绝',
  INVITATION_REVOKED: '协作邀请已撤回',
  ROLE_CHANGED: '协作权限已更新',
  MEMBER_REMOVED: '你已不再参与该行程',
  OWNERSHIP_TRANSFERRED: '行程负责人已变更',
}
const label = (type) => labels[type] || '行程协作已更新'
const formatTime = (value) => new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'medium', timeStyle: 'short',
}).format(new Date(value))
</script>
