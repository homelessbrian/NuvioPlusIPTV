package com.nuvio.tv.settings.sharing
import kotlinx.coroutines.flow.MutableStateFlow
/** Multi-owner copies cannot be exported halfway through or race a restore. */
internal object SharingTransactions {
 private val epoch=MutableStateFlow(0L)
 fun begin():Long {
  val current=epoch.value
  check(current%2L==0L && epoch.compareAndSet(current,current+1)) { "Settings are being restored or copied. Try again." }
  return current+1
 }
 fun finish(token:Long) {check(epoch.compareAndSet(token,token+1))}
 fun snapshot():Long=epoch.value.also {check(it%2L==0L) { "Settings are being copied. Sync will retry." }}
 fun verify(token:Long) {check(epoch.value==token) { "Settings changed while preparing sync. Sync will retry." }}
}
