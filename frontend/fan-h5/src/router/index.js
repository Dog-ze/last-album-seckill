import { createRouter, createWebHistory } from 'vue-router'
import { readFanSession } from '../stores/user'
import { resolveFanRoute } from '../../../shared/auth-route.mjs'
import LoginView from '../views/auth/LoginView.vue'
import RegisterView from '../views/auth/RegisterView.vue'
import ActivityView from '../views/activity/ActivityView.vue'
import ActivityListView from '../views/activity/ActivityListView.vue'
import OrderListView from '../views/order/OrderListView.vue'
import WaitlistCenterView from '../views/waitlist/WaitlistCenterView.vue'
import ProfileView from '../views/profile/ProfileView.vue'
import NotificationCenterView from '../views/notification/NotificationCenterView.vue'
import SupportChatView from '../views/support/SupportChatView.vue'
import PlatformSupportView from '../views/support/PlatformSupportView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/activity' },
    { path: '/login', component: LoginView },
    { path: '/register', component: RegisterView },
    { path: '/activity', component: ActivityListView, meta: { requiresAuth: true } },
    { path: '/activity/:activityId', component: ActivityView, meta: { requiresAuth: true } },
    { path: '/orders', component: OrderListView, meta: { requiresAuth: true } },
    { path: '/orders/:orderId/support', component: SupportChatView, meta: { requiresAuth: true } },
    { path: '/platform-support/:conversationId?', component: PlatformSupportView, meta: { requiresAuth: true } },
    { path: '/waitlist', component: WaitlistCenterView, meta: { requiresAuth: true } },
    { path: '/profile', component: ProfileView, meta: { requiresAuth: true } },
    { path: '/notifications', component: NotificationCenterView, meta: { requiresAuth: true } },
  ],
})

router.beforeEach((to) => resolveFanRoute(to.meta, readFanSession().token))

export default router
