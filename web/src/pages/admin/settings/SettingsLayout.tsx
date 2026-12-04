import { Outlet } from 'react-router';
import { PageHeader } from '../../../components/PageHeader';

/**
 * The Settings area shell. The navigation lives in the app sidebar (a collapsible "Settings" group, like Identities
 * and Secrets); this just frames the selected settings page.
 */
export function SettingsLayout() {
  return (
    <>
      <PageHeader title="Settings" />
      <Outlet />
    </>
  );
}
