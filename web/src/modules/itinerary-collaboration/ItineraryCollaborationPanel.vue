<template>
  <aside v-show="open" class="travel-panel itinerary-collaboration-panel" aria-labelledby="collaboration-panel-title">
    <header class="collaboration-panel-header">
      <div>
        <p class="travel-page__eyebrow">TRAVEL TOGETHER</p>
        <h2 id="collaboration-panel-title">行程协作</h2>
        <p>成员和权限以服务器记录为准，负责人可随时调整。</p>
      </div>
      <button class="itinerary-text-button" type="button" aria-label="关闭行程协作" @click="$emit('close')">关闭</button>
    </header>

    <p v-if="loading" class="collaboration-muted" role="status">正在加载协作信息…</p>
    <template v-else>
      <div v-if="open && safeError" ref="errorSummary" class="collaboration-error-summary" tabindex="-1" role="alert">
        <strong>协作操作未完成</strong>
        <p>{{ safeError }}</p>
        <button v-if="lastAction" class="travel-secondary-button" type="button" aria-label="重试协作操作" @click="retry">重试</button>
      </div>

      <section v-if="pendingInvitations.length" class="collaboration-invitations" aria-labelledby="pending-invitations-title">
        <h3 id="pending-invitations-title">待回应的邀请</h3>
        <ul>
          <li v-for="invitation in pendingInvitations" :key="invitation.invitationId">
            <span>你受邀以“{{ roleLabel(invitation.role) }}”身份加入行程 {{ invitation.itineraryId }}。</span>
            <div class="itinerary-inline-actions">
              <button class="travel-secondary-button" type="button" :disabled="isBusy(`accept:${invitation.invitationId}`)" @click="accept(invitation.invitationId)">接受</button>
              <button class="itinerary-text-button itinerary-text-button--danger" type="button" :disabled="isBusy(`decline:${invitation.invitationId}`)" @click="decline(invitation.invitationId)">拒绝</button>
            </div>
          </li>
        </ul>
      </section>

      <section class="collaboration-members" aria-labelledby="collaboration-members-title">
        <div class="collaboration-section-heading">
          <h3 id="collaboration-members-title">协作成员</h3>
          <span>{{ activeMemberCount }} 位可协作</span>
        </div>
        <p v-if="access.known && !access.canEdit" class="collaboration-read-only" role="status">你拥有只读权限，可以查看行程但不能修改内容。</p>
        <p v-else-if="!state.members.length" class="collaboration-muted">暂无可显示的协作成员。</p>
        <ul v-else class="collaboration-member-list">
          <li v-for="member in state.members" :key="member.memberId" class="collaboration-member-row">
            <div>
              <strong>{{ member.displayName || `成员 ${member.memberId}` }}</strong>
              <span>{{ member.owner ? '负责人' : `${roleLabel(member.role)} · ${stateLabel(member.state)}` }}</span>
            </div>
            <div v-if="access.isOwner && !member.owner" class="collaboration-member-actions">
              <label :for="`collaboration-role-${member.memberId}`">权限</label>
              <select
                :id="`collaboration-role-${member.memberId}`"
                :value="member.role"
                :disabled="member.state !== 'ACTIVE' || isBusy(`role:${member.memberId}:EDITOR`) || isBusy(`role:${member.memberId}:READER`)"
                @change="changeRole(member.memberId, $event.target.value)"
              >
                <option value="EDITOR">可编辑</option>
                <option value="READER">只读</option>
              </select>
              <button class="itinerary-text-button" type="button" :disabled="isBusy(`transfer:${member.memberId}:${itineraryVersion}`)" @click="transfer(member)">转让负责人</button>
              <button class="itinerary-text-button itinerary-text-button--danger" type="button" :disabled="isBusy(`remove:${member.memberId}`)" @click="remove(member)">移除</button>
            </div>
          </li>
        </ul>
      </section>

      <form v-if="access.isOwner" class="collaboration-invite-form" aria-label="邀请协作成员" @submit.prevent="invite">
        <h3>邀请成员</h3>
        <div v-if="inviteEmailError" ref="inviteErrorSummary" class="collaboration-inline-error" tabindex="-1" role="alert">{{ inviteEmailError }}</div>
        <div class="itinerary-field">
          <label for="collaboration-invite-email">对方邮箱</label>
          <input id="collaboration-invite-email" v-model.trim="inviteForm.email" type="email" inputmode="email" autocomplete="email" aria-describedby="collaboration-invite-help collaboration-invite-error" @blur="validateInviteEmail">
          <small id="collaboration-invite-help">对方需已完成邮箱验证；发送邀请不需要短信验证。</small>
          <small v-if="inviteEmailError" id="collaboration-invite-error" class="itinerary-field__error">{{ inviteEmailError }}</small>
        </div>
        <div class="itinerary-field">
          <label for="collaboration-invite-role">初始权限</label>
          <select id="collaboration-invite-role" v-model="inviteForm.role">
            <option value="EDITOR">可编辑</option>
            <option value="READER">只读</option>
          </select>
        </div>
        <button class="travel-primary-button" type="submit" :disabled="isBusy(inviteKey)">发送邀请</button>
      </form>

      <CollaborationNotificationList
        :notifications="state.notifications"
        :loading="state.loadingNotifications"
        :error="notificationError"
        :has-more="Boolean(state.nextNotificationCursor)"
        @mark-read="markRead"
        @load-more="loadMoreNotifications"
      />
    </template>
  </aside>
</template>

<script setup>
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue'
import CollaborationNotificationList from './CollaborationNotificationList.vue'
import { createItineraryCollaboration } from './itineraryCollaboration.js'
import { itineraryCollaborationHttp, itineraryCollaborationHttpKey } from './itineraryCollaborationHttp.js'
import './itineraryCollaboration.css'

const props = defineProps({
  itineraryId: { type: [String, Number], required: true },
  itineraryVersion: { type: [String, Number], required: true },
  viewerMemberId: { type: [String, Number], default: '' },
  open: { type: Boolean, default: false },
})
const emit = defineEmits(['access-change', 'changed', 'close'])
const api = inject(itineraryCollaborationHttpKey, itineraryCollaborationHttp)
const collaboration = createItineraryCollaboration({ itineraryId: props.itineraryId, api, uuid: () => crypto.randomUUID() })
const state = collaboration.state
const loading = ref(true)
const inviteForm = reactive({ email: '', role: 'EDITOR' })
const inviteEmailError = ref('')
const errorSummary = ref(null)
const inviteErrorSummary = ref(null)
const lastAction = ref(null)
const notificationError = ref('')

const access = computed(() => collaboration.accessFor(props.viewerMemberId))
const pendingInvitations = computed(() => state.pendingInvitations.filter((item) => String(item.itineraryId) === String(props.itineraryId)))
const activeMemberCount = computed(() => state.members.filter((member) => member.state === 'ACTIVE').length)
const inviteKey = computed(() => `invite:${inviteForm.email.trim().toLowerCase()}:${inviteForm.role}`)
const safeError = computed(() => state.error?.message || '')
const isBusy = (key) => collaboration.isPending(key)
const roleLabel = (role) => ({ EDITOR: '可编辑', READER: '只读' }[role] || '协作成员')
const stateLabel = (value) => ({ INVITED: '待接受', ACTIVE: '已加入', DECLINED: '已拒绝', REMOVED: '已移除' }[value] || '状态未知')

watch(access, (value) => emit('access-change', value), { immediate: true })
watch(safeError, async (value) => {
  if (value) await nextTick(() => errorSummary.value?.focus())
})

const validateInviteEmail = () => {
  const valid = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(inviteForm.email)
  inviteEmailError.value = valid ? '' : '请输入可接收邀请的有效邮箱地址。'
  return valid
}
const run = async (action) => {
  lastAction.value = action
  try { return await action() } catch { return null }
}
const invite = async () => {
  if (!validateInviteEmail()) {
    await nextTick(() => inviteErrorSummary.value?.focus())
    return
  }
  const result = await run(() => collaboration.invite({ inviteeEmail: inviteForm.email, role: inviteForm.role }))
  if (result) inviteForm.email = ''
}
const accept = async (invitationId) => {
  if (await run(() => collaboration.accept(invitationId))) emit('changed')
}
const decline = async (invitationId) => {
  if (await run(() => collaboration.decline(invitationId))) emit('changed')
}
const changeRole = (memberId, role) => run(() => collaboration.changeRole(memberId, role))
const remove = async (member) => {
  if (!window.confirm(`确定移除“${member.displayName || member.memberId}”吗？对方将无法继续编辑此行程。`)) return
  await run(() => collaboration.remove(member.memberId))
}
const transfer = async (member) => {
  if (!window.confirm(`确定将负责人转让给“${member.displayName || member.memberId}”吗？你将变为可编辑成员。`)) return
  await run(() => collaboration.transferOwnership(member.memberId, Number(props.itineraryVersion)))
}
const retry = () => lastAction.value?.()
const markRead = async (notificationId) => { await run(() => collaboration.markNotificationRead(notificationId)) }
const loadMoreNotifications = async () => {
  notificationError.value = ''
  try { await collaboration.loadNotifications({ append: true }) } catch (error) { notificationError.value = error.message || '通知暂时无法加载。' }
}

onMounted(async () => {
  if (!props.viewerMemberId) {
    loading.value = false
    return
  }
  try {
    await Promise.all([
      collaboration.loadPendingInvitations(),
      collaboration.loadNotifications(),
    ])
    if (!pendingInvitations.value.length) await collaboration.loadMembers()
  } catch { /* 错误由面板保留并可重试，不暴露服务端内部细节。 */ }
  finally { loading.value = false }
})
</script>
