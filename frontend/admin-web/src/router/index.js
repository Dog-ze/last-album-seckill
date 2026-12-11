import { createRouter, createWebHistory } from 'vue-router'
import { resolveAdminRoute } from '../../../shared/auth-route.mjs'
import RecoveryView from '../views/RecoveryView.vue'
import LoginView from '../views/LoginView.vue'
import DashboardView from '../views/DashboardView.vue'
import MerchantReviewsView from '../views/MerchantReviewsView.vue'
import AlbumReviewsView from '../views/AlbumReviewsView.vue'
import ActivityReviewsView from '../views/ActivityReviewsView.vue'
import WaitlistManagementView from '../views/WaitlistManagementView.vue'
import OrderManagementView from '../views/OrderManagementView.vue'
import RefundReviewQueueView from '../views/RefundReviewQueueView.vue'
import PlatformSupportView from '../views/PlatformSupportView.vue'
import FanSupportView from '../views/FanSupportView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/dashboard' },
    { path: '/recovery', component: RecoveryView, meta: { requiresAdmin: true } },
    { path: '/login', component: LoginView },
    { path: '/dashboard', component: DashboardView, meta: { requiresAdmin: true } },
    { path: '/merchant-reviews', component: MerchantReviewsView, meta: { requiresAdmin: true } },
    { path: '/album-reviews', component: AlbumReviewsView, meta: { requiresAdmin: true } },
    { path: '/activity-reviews', component: ActivityReviewsView, meta: { requiresAdmin: true } },
    { path: '/waitlist', component: WaitlistManagementView, meta: { requiresAdmin: true } },
    { path: '/orders', component: OrderManagementView, meta: { requiresAdmin: true } },
    { path: '/refund-reviews', component: RefundReviewQueueView, meta: { requiresAdmin: true } },
    { path: '/platform-support', component: PlatformSupportView, meta: { requiresAdmin: true } },
    { path: '/fan-support', component: FanSupportView, meta: { requiresAdmin: true } },
  ],
})

router.beforeEach((to) => resolveAdminRoute(to.path, to.meta, localStorage.getItem('admin_token'), localStorage.getItem('admin_user')))

export default router
