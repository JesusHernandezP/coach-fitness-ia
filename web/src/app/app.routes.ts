import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth.guard';
import { ragFeatureGuard } from './core/features/rag-feature.guard';
import { ShellComponent } from './layout/shell.component';

export const routes: Routes = [
  {
    path: '',
    component: ShellComponent,
    canActivate: [authGuard],
    children: [
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
      {
        path: 'dashboard',
        loadComponent: () =>
          import('./features/dashboard/dashboard.component').then((m) => m.DashboardComponent),
      },
      {
        path: 'chat',
        loadComponent: () => import('./features/chat/chat.component').then((m) => m.ChatComponent),
      },
      {
        path: 'profile',
        loadComponent: () =>
          import('./features/profile/profile.component').then((m) => m.ProfileComponent),
      },
      {
        path: 'documents',
        canMatch: [ragFeatureGuard],
        loadComponent: () =>
          import('./features/documents/documents.component').then((m) => m.DocumentsComponent),
      },
      {
        path: 'ai-lab',
        canMatch: [ragFeatureGuard],
        loadComponent: () =>
          import('./features/ai-lab/ai-lab.component').then((m) => m.AiLabComponent),
      },
    ],
  },
  {
    path: 'login',
    loadComponent: () => import('./core/auth/login.component').then((m) => m.LoginComponent),
  },
  {
    path: 'register',
    loadComponent: () => import('./core/auth/register.component').then((m) => m.RegisterComponent),
  },
  { path: '**', redirectTo: 'dashboard' },
];
