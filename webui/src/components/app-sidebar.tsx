import {
  Compass,
  Gem,
  LayoutDashboard,
  Pickaxe,
  Radar,
  Settings,
  Swords,
  Trash2,
  Utensils,
  type LucideIcon,
} from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { EASE_OUT } from "@/lib/motion"
import { Badge } from "@/components/ui/badge"
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupContent,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarMenu,
  SidebarMenuButton,
  SidebarMenuItem,
  useSidebar,
} from "@/components/ui/sidebar"
import { useI18n, type MessageKey } from "@/lib/i18n"
import { usePage, type PageKey } from "@/lib/page"
import type { BotSnapshot } from "@/lib/types"
import { cn } from "@/lib/utils"

interface NavItem {
  page: PageKey
  icon: LucideIcon
  labelKey: MessageKey
}

const NAV_GROUPS: { labelKey: MessageKey; items: NavItem[] }[] = [
  {
    labelKey: "nav.group.control",
    items: [
      { page: "overview", icon: LayoutDashboard, labelKey: "nav.overview" },
      { page: "mining", icon: Pickaxe, labelKey: "nav.mining" },
      { page: "targets", icon: Radar, labelKey: "nav.targets" },
    ],
  },
  {
    labelKey: "nav.group.settings",
    items: [
      { page: "settings-mining", icon: Gem, labelKey: "nav.settings.mining" },
      { page: "settings-explore", icon: Compass, labelKey: "nav.settings.explore" },
      { page: "settings-combat", icon: Swords, labelKey: "nav.settings.combat" },
      { page: "settings-auto-eat", icon: Utensils, labelKey: "nav.settings.autoEat" },
      { page: "settings-auto-clean", icon: Trash2, labelKey: "nav.settings.autoClean" },
      { page: "settings-system", icon: Settings, labelKey: "nav.settings.system" },
    ],
  },
]

export function AppSidebar({ snapshot }: { snapshot: BotSnapshot }) {
  const { t } = useI18n()
  const { page, navigate } = usePage()
  const { state, isMobile, setOpenMobile } = useSidebar()
  const collapsed = state === "collapsed" && !isMobile

  const go = (next: PageKey) => {
    navigate(next)
    setOpenMobile(false)
  }

  return (
    <Sidebar label={t("nav.title")}>
      <SidebarHeader>
        <div className={cn("flex h-11 items-center overflow-hidden", collapsed && "justify-center")}>
          <AnimatePresence initial={false}>
            {!collapsed && (
              <motion.div
                key="brand"
                initial={{ opacity: 0, x: -8 }}
                animate={{ opacity: 1, x: 0 }}
                exit={{ opacity: 0, x: -8 }}
                transition={{ duration: 0.18, ease: EASE_OUT }}
                className="flex min-w-0 flex-1 items-center gap-2"
              >
                <span className="truncate text-[15px] leading-5 font-semibold tracking-tight">CraftBot</span>
                <Badge tone="neutral" className="ml-auto shrink-0 font-mono">
                  v{snapshot.version}
                </Badge>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </SidebarHeader>

      <SidebarContent>
        {NAV_GROUPS.map((group) => (
          <SidebarGroup key={group.labelKey}>
            <SidebarGroupLabel>{t(group.labelKey)}</SidebarGroupLabel>
            <SidebarGroupContent>
              <SidebarMenu>
                {group.items.map((item) => (
                  <SidebarMenuItem key={item.page}>
                    <SidebarMenuButton
                      icon={item.icon}
                      active={page === item.page}
                      onClick={() => go(item.page)}
                    >
                      {t(item.labelKey)}
                    </SidebarMenuButton>
                  </SidebarMenuItem>
                ))}
              </SidebarMenu>
            </SidebarGroupContent>
          </SidebarGroup>
        ))}
      </SidebarContent>

      <SidebarFooter>
        <AnimatePresence initial={false}>
          {!collapsed && (
            <motion.div
              key="footer"
              initial={{ opacity: 0, y: 6 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: 6 }}
              transition={{ duration: 0.18, ease: EASE_OUT }}
              className="px-1.5 text-xs text-muted-foreground"
            >
              <div className="flex items-center gap-1.5 font-medium text-sidebar-foreground">
                <span className="size-1.5 rounded-full bg-success" aria-hidden />
                CraftBot v{snapshot.version}
              </div>
              <div className="pl-3 font-mono tabular-nums">{t("nav.footer.address", { port: snapshot.port })}</div>
            </motion.div>
          )}
        </AnimatePresence>
      </SidebarFooter>
    </Sidebar>
  )
}
