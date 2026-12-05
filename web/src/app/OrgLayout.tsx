import {
  Alert,
  Anchor,
  AppShell,
  Badge,
  Burger,
  Center,
  Divider,
  Group,
  Loader,
  NavLink,
  ScrollArea,
  Stack,
  Text,
  Title,
} from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import {
  IconArrowsExchange,
  IconBell,
  IconChecklist,
  IconBuildingSkyscraper,
  IconAlertTriangle,
  IconCertificate,
  IconRobot,
  IconHistory,
  IconKey,
  IconListDetails,
  IconLock,
  IconLogout,
  IconPlug,
  IconSettings,
  IconUserPlus,
  IconUsers,
} from '@tabler/icons-react';
import { useState, type ReactNode } from 'react';
import { Link, Outlet, useLocation, useSearchParams } from 'react-router';
import { ApiError } from '../api/client';
import { useOrgContext } from '../api/hooks';
import { AdminNotices } from '../components/AdminNotices';
import { SignInPage } from './SignInPage';
import { OrgStateContext, useOrg } from './OrgContext';

/**
 * Every page of the app: loads who is signed in, shows the vertical navigation and the "acting as" banner, and refuses
 * people who are not members.
 */
export function OrgLayout() {
  const [params] = useSearchParams();
  const as = params.get('as');
  const query = useOrgContext(as);

  if (query.isPending) {
    return (
      <Center h="60vh">
        <Loader size="sm" />
      </Center>
    );
  }
  if (query.isError) {
    return <NoAccess error={query.error} />;
  }

  const ctx = query.data;
  const link = (path: string, target: string | null = as) => {
    const base = path || '/';
    return target ? `${base}?as=${encodeURIComponent(target)}` : base;
  };

  return (
    <OrgStateContext.Provider value={{ ctx, as, link }}>
      <Shell />
    </OrgStateContext.Provider>
  );
}

function Shell() {
  const { ctx, link } = useOrg();
  const [opened, { toggle, close }] = useDisclosure();

  return (
    <AppShell
      header={{ height: { base: 56, sm: 0 } }}
      navbar={{ width: 260, breakpoint: 'sm', collapsed: { mobile: !opened } }}
      padding="md"
    >
      <AppShell.Header hiddenFrom="sm">
        <Group h="100%" px="md">
          <Burger opened={opened} onClick={toggle} size="sm" aria-label="Toggle navigation" />
          <Text fw={600} truncate>
            {ctx.orgName}
          </Text>
        </Group>
      </AppShell.Header>

      <AppShell.Navbar p="md" component="nav" aria-label="Main">
        <AppShell.Section>
          <Group justify="space-between" wrap="nowrap" mb="md">
            <Text fw={700} size="lg" truncate>
              {ctx.orgName}
            </Text>
            {ctx.admin && (
              <Badge variant="light" size="sm">
                admin
              </Badge>
            )}
          </Group>
        </AppShell.Section>

        <AppShell.Section grow component={ScrollArea}>
          <Stack gap={2}>
            <NavItem to={link('')} end icon={<IconKey size={18} />} label="Credentials" onNavigate={close} />
            <NavItem
              to={link('/tokens')}
              icon={<IconArrowsExchange size={18} />}
              label="Exchange tokens"
              onNavigate={close}
            />
          </Stack>
          {ctx.admin && (
            <>
              <Text size="xs" fw={600} c="dimmed" tt="uppercase" mt="lg" mb={4} px="sm">
                Admin
              </Text>
              <Stack gap={2}>
                <NavGroup
                  label="Identities"
                  icon={<IconRobot size={18} />}
                  childPaths={['/admin/identities', '/admin/issuers']}
                >
                  <NavItem
                    to={link('/admin/identities', null)}
                    icon={<IconRobot size={18} />}
                    label="Identities"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/issuers', null)}
                    icon={<IconCertificate size={18} />}
                    label="Issuers"
                    onNavigate={close}
                  />
                </NavGroup>
                <NavGroup label="Secrets" icon={<IconLock size={18} />} childPaths={['/admin/specs', '/admin/sources']}>
                  <NavItem
                    to={link('/admin/specs', null)}
                    icon={<IconListDetails size={18} />}
                    label="Specs"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/sources', null)}
                    icon={<IconPlug size={18} />}
                    label="Sources"
                    onNavigate={close}
                  />
                </NavGroup>
                <NavItem
                  to={link('/admin/users', null)}
                  icon={<IconUsers size={18} />}
                  label="Users"
                  onNavigate={close}
                />
                <NavItem
                  to={link('/admin/access-reviews', null)}
                  icon={<IconChecklist size={18} />}
                  label="Access reviews"
                  onNavigate={close}
                />
                <NavGroup label="Settings" icon={<IconSettings size={18} />} childPaths={['/admin/settings']}>
                  <NavItem
                    to={link('/admin/settings/general', null)}
                    icon={<IconBuildingSkyscraper size={18} />}
                    label="General"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/admins', null)}
                    icon={<IconUsers size={18} />}
                    label="Admins"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/secret-store', null)}
                    icon={<IconLock size={18} />}
                    label="Secret store"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/tokens', null)}
                    icon={<IconArrowsExchange size={18} />}
                    label="Exchange tokens"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/provisioning', null)}
                    icon={<IconUserPlus size={18} />}
                    label="Provisioning"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/api-keys', null)}
                    icon={<IconKey size={18} />}
                    label="API keys"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/notifications', null)}
                    icon={<IconBell size={18} />}
                    label="Notifications"
                    onNavigate={close}
                  />
                  <NavItem
                    to={link('/admin/settings/audit', null)}
                    icon={<IconHistory size={18} />}
                    label="Audit"
                    onNavigate={close}
                  />
                </NavGroup>
                <NavItem
                  to={link('/admin/leaks', null)}
                  icon={<IconAlertTriangle size={18} />}
                  label="Leaks"
                  onNavigate={close}
                />
                <NavItem
                  to={link('/admin/audit', null)}
                  icon={<IconHistory size={18} />}
                  label="Audit"
                  onNavigate={close}
                />
              </Stack>
            </>
          )}
        </AppShell.Section>

        <AppShell.Section>
          <Divider my="sm" />
          <Text size="sm" fw={500} px="sm" truncate>
            {ctx.userName}
          </Text>
          {(ctx.contactName || ctx.contactEmail) && (
            <Text size="xs" c="dimmed" px="sm" truncate>
              Questions?{' '}
              {ctx.contactEmail ? (
                <Anchor href={`mailto:${ctx.contactEmail}`} size="xs">
                  {ctx.contactName || ctx.contactEmail}
                </Anchor>
              ) : (
                ctx.contactName
              )}
            </Text>
          )}
          <NavLink component="a" href="/oauth/logout" label="Log out" leftSection={<IconLogout size={18} />} />
          <AboutLine version={ctx.version} sourceUrl={ctx.sourceUrl} />
        </AppShell.Section>
      </AppShell.Navbar>

      <AppShell.Main>
        {ctx.acting && (
          <Alert color="blue" mb="md" title="Acting as an identity">
            You are acting as <strong>{ctx.acting.name}</strong>.{' '}
            <Anchor component={Link} to={link('', null)}>
              Stop
            </Anchor>
          </Alert>
        )}
        <AdminNotices />
        <Outlet />
      </AppShell.Main>
    </AppShell>
  );
}

/** One quiet line under Log out: the version (the first support question) and where the docs and source are. */
function AboutLine({ version, sourceUrl }: { version: string; sourceUrl: string }) {
  return (
    <Text size="xs" c="dimmed" px="sm" mt={4} title="Credvane, by Commitwise">
      Credvane {/^\d/.test(version) ? `v${version}` : version} ·{' '}
      <Anchor href="https://credvane.dev/docs" target="_blank" rel="noreferrer" size="xs" c="dimmed">
        Docs
      </Anchor>{' '}
      ·{' '}
      <Anchor href={sourceUrl} target="_blank" rel="noreferrer" size="xs" c="dimmed">
        Source
      </Anchor>
    </Text>
  );
}

function NavItem({
  to,
  label,
  icon,
  end,
  onNavigate,
}: {
  to: string;
  label: string;
  icon: ReactNode;
  end?: boolean;
  onNavigate: () => void;
}) {
  const { pathname } = useLocation();
  const path = to.split('?')[0] ?? to;
  const active = end ? pathname === path : pathname === path || pathname.startsWith(`${path}/`);
  return <NavLink component={Link} to={to} label={label} leftSection={icon} active={active} onClick={onNavigate} />;
}

/**
 * A collapsing nav section whose children are sub-pages. It starts open when one of its pages is active, and opens
 * itself whenever navigation lands inside it, while still letting a person collapse it by hand.
 */
function NavGroup({
  label,
  icon,
  childPaths,
  children,
}: {
  label: string;
  icon: ReactNode;
  childPaths: string[];
  children: ReactNode;
}) {
  const { pathname } = useLocation();
  const active = childPaths.some((p) => pathname === p || pathname.startsWith(`${p}/`));
  const [opened, setOpened] = useState(active);
  // Open the group when navigation moves into it (adjusting state to a changed prop during render, not in an effect).
  const [wasActive, setWasActive] = useState(active);
  if (active !== wasActive) {
    setWasActive(active);
    if (active) setOpened(true);
  }
  return (
    <NavLink label={label} leftSection={icon} childrenOffset={28} opened={opened} onChange={setOpened}>
      {children}
    </NavLink>
  );
}

function NoAccess({ error }: { error: Error }) {
  if (error instanceof ApiError && error.status === 401) {
    return <SignInPage />;
  }
  return (
    <Center h="60vh">
      <Stack maw={420} gap="md" align="flex-start">
        <Title order={3}>No access</Title>
        <Text c="dimmed">{error.message}</Text>
        <Anchor href="/oauth/logout">Sign out</Anchor>
      </Stack>
    </Center>
  );
}
