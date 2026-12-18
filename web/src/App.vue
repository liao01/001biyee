<template>
  <a-config-provider :theme="{ token: { colorPrimary: '#e7354f', borderRadius: 10 } }">
    <router-view />
  </a-config-provider>
</template>