import React from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider, App as AntApp, theme } from 'antd';
import trTR from 'antd/locale/tr_TR';
import 'antd/dist/reset.css';
import './styles.css';
import Dashboard from './App';

createRoot(document.getElementById('root')).render(
  <ConfigProvider locale={trTR} theme={{ algorithm: theme.darkAlgorithm, token: {
    colorPrimary: '#b9ed83', colorInfo: '#b9ed83', colorSuccess: '#b9ed83', colorError: '#f18a8c',
    colorBgBase: '#0d1117', colorBgContainer: '#151b23', colorBgElevated: '#1b232e',
    colorText: '#eef2f6', colorTextSecondary: '#a3afbd', colorBorder: '#303b48',
    borderRadius: 12, controlHeight: 38, fontSize: 14,
    fontFamily: "Inter, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif"
  }, components: { Button: { primaryColor: '#17250c', primaryShadow: 'none' },
    Table: { headerBg: '#10161e', rowHoverBg: '#1c2630', borderColor: '#27303c' } } }}>
    <AntApp><Dashboard /></AntApp>
  </ConfigProvider>
);
