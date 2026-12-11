import { createRouter, createWebHistory } from 'vue-router'
import { resolveMerchantRoute } from '../../../shared/auth-route.mjs'
import ApplyView from '../views/ApplyView.vue'
import LoginView from '../views/LoginView.vue'
import ApplicationStatusView from '../views/ApplicationStatusView.vue'
import ResubmitApplicationView from '../views/ResubmitApplicationView.vue'
import DashboardView from '../views/DashboardView.vue'
import AlbumManagementView from '../views/AlbumManagementView.vue'
import ActivityManagementView from '../views/ActivityManagementView.vue'
import WaitlistManagementView from '../views/WaitlistManagementView.vue'
import RefundManagementView from '../views/RefundManagementView.vue'
import SupportManagementView from '../views/SupportManagementView.vue'
import PlatformSupportView from '../views/PlatformSupportView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/login' },
    { path: '/apply', component: ApplyView },
    { path: '/login', component: LoginView },
    { path: '/application-status', component: ApplicationStatusView, meta: { requiresApplicant: true } },
    { path: '/resubmit-application', component: ResubmitApplicationView, meta: { requiresApplicant: true } },
    { path: '/dashboard', component: DashboardView, meta: { requiresMerchant: true } },
    { path: '/albums', component: AlbumManagementView, meta: { requiresMerchant: true } },
    { path: '/activities', component: ActivityManagementView, meta: { requiresMerchant: true } },
    { path: '/waitlist', component: WaitlistManagementView, meta: { requiresMerchant: true } },
    { path: '/refund-requests', component: RefundManagementView, meta: { requiresMerchant: true } },
    { path: '/support', component: SupportManagementView, meta: { requiresMerchant: true } },
    { path: '/platform-support', component: PlatformSupportView, meta: { requiresMerchant: true } },
  ],
})

router.beforeEach((to) => resolveMerchantRoute(to.path, to.meta, localStorage.getItem('merchant_token'), localStorage.getItem('merchant_user')))

export default router
