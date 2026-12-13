<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { api, type User } from './api'
const props = defineProps<{ user: User | null }>()
const emit = defineEmits<{ changed: [] }>()
const labels = {
  login: '登录',
  register: '注册',
  verify: '验证邮箱',
  recover: '找回密码',
  reset: '重置密码',
}
const mode = ref<keyof typeof labels>('login'),
  email = ref(''),
  pw = ref(''),
  old = ref(''),
  invite = ref(''),
  code = ref(''),
  info = ref(''),
  busy = ref(false)
const setup = ref({ first: false, localMail: false }),
  admin = ref<{ open: boolean; users: { ID: number; EMAIL: string; ENABLED: boolean }[] } | null>(null)
async function loadAdmin() {
  admin.value = await api('admin')
}
async function run(fn: () => Promise<void>) {
  busy.value = true
  info.value = ''
  try {
    await fn()
  } catch (e) {
    info.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
onMounted(() =>
  run(async () => {
    setup.value = await api('setup')
    if (props.user?.ADMIN) await loadAdmin()
  }),
)
async function submit() {
  await api(mode.value, {
    email: email.value,
    password: pw.value,
    code: code.value,
    invite: invite.value,
  })
  if (mode.value === 'login') return emit('changed')
  const was = mode.value
  mode.value = was === 'register' ? 'verify' : was === 'recover' ? 'reset' : 'login'
  pw.value = ''
  code.value = ''
  info.value = was === 'register' || was === 'recover' ? '请查看验证邮件。' : '操作成功，请登录。'
}
async function password() {
  await api('password', { old: old.value, password: pw.value })
  emit('changed')
}
async function signout() {
  await api('logout', {})
  emit('changed')
}
async function invitation() {
  invite.value = (await api<{ code: string }>('admin/invite', {})).code
}
async function registration() {
  await api('admin/registration', { open: !admin.value?.open })
  await loadAdmin()
}
async function toggle(id: number, enabled: boolean) {
  await api('admin/user/' + id, { enabled })
  await loadAdmin()
}
</script>
<template>
  <template v-if="!user"
    ><form class="account-form" @submit.prevent="run(submit)">
      <h3>{{ labels[mode] }}</h3>
      <label v-if="['login', 'register', 'recover'].includes(mode)"
        >邮箱<input v-model.trim="email" required type="email" autocomplete="email" /></label
      ><label v-if="mode === 'register' && !setup.first"
        >邀请码<input required v-model.trim="invite" /></label
      ><label v-if="['verify', 'reset'].includes(mode)"
        >一次性验证码<input required v-model.trim="code" /></label
      ><label v-if="['login', 'register', 'reset'].includes(mode)"
        >密码<input required minlength="8" type="password" v-model="pw"
      /></label>
      <p>
        <button class="primary" :disabled="busy">{{ labels[mode] }}</button>
      </p>
    </form>
    <div class="tabs">
      <button
        v-for="(label, key) in labels"
        :key="key"
        v-show="mode !== key"
        @click="
          () => {
            mode = key
            info = ''
          }
        "
      >
        {{ label }}
      </button>
    </div>
    <small v-if="setup.localMail && mode !== 'login'"
      >本地试用的验证码在项目 data/mailbox.txt 中。</small
    ></template
  >
  <template v-else
    ><div class="admin-row">
      <b>{{ user.EMAIL }}</b
      ><button class="link" @click="run(signout)">退出账号</button>
    </div>
    <form @submit.prevent="run(password)">
      <label
        >当前密码<input required type="password" autocomplete="current-password" v-model="old" /></label
      ><label>新密码<input required minlength="8" type="password" v-model="pw" /></label
      ><button :disabled="busy">修改密码</button>
    </form>

    <section class="admin" v-if="admin">
      <h3>站主管理</h3>
      <button @click="run(invitation)">生成邀请码</button
      ><button @click="run(registration)">{{ admin.open ? '暂停注册' : '恢复注册' }}</button
      ><input v-if="invite" readonly :value="invite" aria-label="邀请码" />
      <p class="admin-row" v-for="u in admin.users" :key="u.ID">
        {{ u.EMAIL }}
        <button v-if="u.ID !== user.ID" @click="run(() => toggle(u.ID, !u.ENABLED))">
          {{ u.ENABLED ? '停用' : '恢复' }}
        </button>
      </p>
    </section></template
  >
  <p role="status">{{ info }}</p>
</template>
