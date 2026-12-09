package kr.co.schedule

import kotlinx.coroutines.Job

/**
 * 스케줄러 이름과 실행 중 작업. 새로 등록한 이름은 시작 로그와 생존 확인에 그대로 나온다.
 */
class SchedulerHealth {
    private val jobs = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Job>>()

    fun track(name: String, job: Job) {
        jobs += name to job
    }

    /** 등록 순서. 앞이 이름, 뒤가 코루틴이 살아 있는지. */
    fun states(): List<Pair<String, Boolean>> = jobs.map { (name, job) -> name to job.isActive }
}
